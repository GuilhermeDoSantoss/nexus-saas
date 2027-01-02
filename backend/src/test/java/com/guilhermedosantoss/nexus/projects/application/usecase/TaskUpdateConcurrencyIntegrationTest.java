package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Mudar tarefas sob concorrência (TSK-03). Uma conexão à parte segura a linha de que todos os
 * concorrentes precisam primeiro; o teste espera até o PostgreSQL mostrá-los todos esperando, e
 * então a solta. Os cenários de disputa aceitam exatamente os resultados que a ordem de locks
 * permite e sempre conferem o invariante no fim; os de fila fixam a ordem e provam o lock que a
 * decide.
 *
 * <ul>
 *   <li>Cinco mudanças a partir da mesma versão: exatamente uma é gravada.
 *   <li>Tornar um membro responsável e rebaixá-lo para VIEWER: nunca sobra um VIEWER responsável
 *       por trabalho aberto; com o rebaixamento na frente da fila, a atribuição é recusada.
 *   <li>Reabrir uma tarefa encerrada e rebaixar o responsável dela: nunca uma tarefa aberta com um
 *       VIEWER.
 *   <li>Mudar uma tarefa e arquivar o projeto dela: com o arquivamento na frente da fila, recusada.
 *   <li>Tornar um participante responsável e removê-lo do projeto: nunca um responsável solto.
 * </ul>
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class TaskUpdateConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private CreateTaskUseCase create;
  @Autowired private UpdateTaskUseCase update;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private AssignProjectMemberUseCase assignMember;
  @Autowired private UnassignProjectMemberUseCase unassignMember;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity member;
  private ProjectId project;

  @BeforeEach
  void aProjectWithAMember() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida alterações");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    assignMember.execute(
        new ProjectMemberCommand(resolver.resolve(owner, a), project, member.identityId()));
  }

  /**
   * Cinco mudanças enviadas da versão 0 de uma vez: uma é gravada, quatro respondem 412, uma versão
   * avança.
   */
  @RepeatedTest(3)
  void onlyOneOfFiveChangesFromTheSameVersionIsStored() throws Exception {
    TaskId task = task(Optional.empty());
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 5; index++) {
      String title = "Versão " + index;
      contenders.add(() -> run(() -> update.execute(change(owner, task, 0, title(title)))));
    }

    Map<String, Long> outcomes = race(taskRow(task), contenders, "%update public.tasks%");

    assertThat(outcomes)
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(DONE, 1L, StaleTaskVersionException.class.getSimpleName(), 4L));
    assertThat(number("select version from public.tasks where id = ?", task.value())).isEqualTo(1);
    assertThat(audited(task, "task.updated")).isEqualTo(1);
  }

  /**
   * Tornar o MEMBER responsável e rebaixá-lo para VIEWER, os dois esperando pela membership dele: o
   * rebaixamento primeiro recusa a atribuição (422); a atribuição primeiro é desfeita pelo
   * rebaixamento, com evento de auditoria. Nunca um VIEWER responsável por trabalho aberto.
   */
  @RepeatedTest(3)
  void aDemotedMemberIsNeverLeftResponsible() throws Exception {
    TaskId task = task(Optional.empty());

    Map<String, Long> outcomes =
        race(
            membershipRow(member.identityId()),
            List.of(
                () ->
                    run(() ->
                        update.execute(change(owner, task, 0, assignee(member.identityId())))),
                () -> run(() -> demote(member.identityId()))),
            "%from public.memberships%");

    assertThat(assigneeOf(task)).isNull();
    if (outcomes.containsKey(TaskAssigneeNotEligibleException.class.getSimpleName())) {
      assertThat(audited(task, "task.assigned")).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(audited(task, "task.unassigned")).isEqualTo(1);
    }
  }

  /**
   * O rebaixamento na fila da membership antes da atribuição: o PostgreSQL o atende primeiro, então
   * a atribuição, esperando com o lock compartilhado dela, lê o papel VIEWER e é recusada. Sem esse
   * lock, ela leria o papel antigo e chegaria depois da limpeza do rebaixamento.
   */
  @RepeatedTest(3)
  void anAssignmentQueuedBehindADemotionIsRefused() throws Exception {
    TaskId task = task(Optional.empty());

    List<String> outcomes =
        queued(
            membershipRow(member.identityId()),
            () -> run(() -> demote(member.identityId())),
            () -> run(() -> update.execute(change(owner, task, 0, assignee(member.identityId())))),
            "%from public.memberships%");

    assertThat(outcomes)
        .containsExactly(DONE, TaskAssigneeNotEligibleException.class.getSimpleName());
    assertThat(assigneeOf(task)).isNull();
  }

  /**
   * Reabrir uma tarefa encerrada do MEMBER enquanto ele é rebaixado: o rebaixamento primeiro mantém
   * o histórico da tarefa encerrada e recusa a reabertura (422); a reabertura primeiro torna a
   * tarefa aberta de novo, e o rebaixamento a deixa sem responsável. Nunca uma tarefa aberta com um
   * VIEWER.
   */
  @RepeatedTest(3)
  void aReopenedTaskIsNeverHeldByAViewer() throws Exception {
    TaskId task = task(Optional.of(member.identityId()));
    setStatus(task, TaskStatus.DONE);
    long version = number("select version from public.tasks where id = ?", task.value());

    race(
        membershipRow(member.identityId()),
        List.of(
            () ->
                run(() ->
                    update.execute(change(owner, task, version, status(TaskStatus.IN_PROGRESS)))),
            () -> run(() -> demote(member.identityId()))),
        "%from public.memberships%");

    String state =
        text(
                "select status || '|' || coalesce(assignee_identity_id::text, '-')"
                    + " from public.tasks where id = ?",
                task.value())
            .getFirst();
    assertThat(state).isIn("DONE|" + member.identityId(), "IN_PROGRESS|-");
  }

  /**
   * O arquivamento na fila do projeto antes de uma mudança de uma das tarefas dele: a mudança,
   * esperando com o lock compartilhado dela, lê o projeto arquivado e é recusada (409).
   */
  @RepeatedTest(3)
  void aChangeQueuedBehindTheArchiveIsRefused() throws Exception {
    TaskId task = task(Optional.empty());

    List<String> outcomes =
        queued(
            projectRow(),
            () ->
                run(() ->
                    archive.execute(
                        new ArchiveProjectCommand(
                            resolver.resolve(admin, a),
                            project,
                            VersionCondition.anyOf(Set.of(0L))))),
            () -> run(() -> update.execute(change(owner, task, 0, title("Depois")))),
            "%from public.projects p%");

    assertThat(outcomes).containsExactly(DONE, ProjectArchivedException.class.getSimpleName());
    assertThat(text("select title from public.tasks where id = ?", task.value()))
        .containsExactly("Disputada");
  }

  /**
   * Tornar o MEMBER responsável enquanto ele é removido do projeto, os dois esperando pelo projeto:
   * a remoção primeiro recusa o responsável (422); a atribuição primeiro é desfeita pela remoção.
   * Nenhuma tarefa fica apontando para uma participação que não existe mais.
   */
  @RepeatedTest(3)
  void aRemovedParticipantIsNeverLeftResponsible() throws Exception {
    TaskId task = task(Optional.empty());

    Map<String, Long> outcomes =
        race(
            projectRow(),
            List.of(
                () ->
                    run(() ->
                        update.execute(change(owner, task, 0, assignee(member.identityId())))),
                () ->
                    run(() ->
                        unassignMember.execute(
                            new ProjectMemberCommand(
                                resolver.resolve(owner, a), project, member.identityId())))),
            "%from public.projects p%");

    assertThat(assigneeOf(task)).isNull();
    assertThat(outcomes.keySet())
        .isSubsetOf(Set.of(DONE, TaskAssigneeNotParticipantException.class.getSimpleName()));
  }

  // ------------------------------------------------------------------------------------- a disputa

  private TaskId task(Optional<IdentityId> assignee) {
    return create
        .execute(
            new CreateTaskCommand(
                resolver.resolve(owner, a), project, "Disputada", null, assignee, Optional.empty()))
        .id();
  }

  private void demote(IdentityId person) {
    changeRole.execute(
        new ChangeMemberRoleCommand(resolver.resolve(admin, a), person, MembershipRole.VIEWER));
  }

  private UpdateTaskCommand change(
      AuthenticatedIdentity caller, TaskId task, long version, Part part) {
    return new UpdateTaskCommand(
        resolver.resolve(caller, a),
        project,
        task,
        part.title(),
        FieldChange.keep(),
        part.status(),
        part.assignee(),
        FieldChange.keep(),
        VersionCondition.anyOf(Set.of(version)));
  }

  private record Part(
      FieldChange<String> title, Optional<TaskStatus> status, FieldChange<IdentityId> assignee) {}

  private static Part title(String value) {
    return new Part(FieldChange.to(value), Optional.empty(), FieldChange.keep());
  }

  private static Part status(TaskStatus value) {
    return new Part(FieldChange.keep(), Optional.of(value), FieldChange.keep());
  }

  private static Part assignee(IdentityId value) {
    return new Part(FieldChange.keep(), Optional.empty(), FieldChange.to(value));
  }

  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (StaleTaskVersionException
        | TaskAssigneeNotEligibleException
        | TaskAssigneeNotParticipantException
        | ProjectArchivedException expected) {
      return expected.getClass().getSimpleName();
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private Map<String, Long> race(
      ContestedRow lock, List<Callable<String>> contenders, String waiting) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      lock.hold(holder);
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitWaiters(contenders.size(), waiting);
      holder.rollback();
      List<String> outcomes = new ArrayList<>();
      for (Future<String> result : results) {
        outcomes.add(result.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
      }
      return outcomes.stream()
          .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
    } finally {
      pool.shutdownNow();
    }
  }

  // O primeiro concorrente entra na fila da linha antes de o segundo partir; devolve os dois
  // resultados.
  private List<String> queued(
      ContestedRow lock, Callable<String> first, Callable<String> second, String waiting)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      lock.hold(holder);
      Future<String> earlier = pool.submit(first);
      awaitWaiters(1, waiting);
      Future<String> later = pool.submit(second);
      awaitWaiters(2, waiting);
      holder.rollback();
      return List.of(
          earlier.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS),
          later.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
    } finally {
      pool.shutdownNow();
    }
  }

  private static void awaitWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                + " and query like ?",
            waiting)
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contenders never all waited on the lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  private ContestedRow projectRow() {
    return new ContestedRow(
        "select 1 from public.projects where tenant_id = ? and id = ? for update",
        a.value(),
        project.value());
  }

  private ContestedRow membershipRow(IdentityId identity) {
    return new ContestedRow(
        "select 1 from public.memberships where tenant_id = ? and identity_id = ? for update",
        a.value(),
        identity.value());
  }

  private ContestedRow taskRow(TaskId task) {
    return new ContestedRow(
        "select 1 from public.tasks where tenant_id = ? and id = ? for update",
        a.value(),
        task.value());
  }

  /**
   * A linha de que todos os concorrentes precisam primeiro, segura com {@code FOR UPDATE} por uma
   * conexão à parte até o teste a soltar. O comando é constante, e os identificadores são
   * parâmetros ligados.
   */
  private record ContestedRow(String sql, Object... parameters) {

    void hold(Connection holder) throws SQLException {
      try (PreparedStatement statement = holder.prepareStatement(sql)) {
        bind(statement, parameters);
        statement.executeQuery().close();
      }
    }
  }

  // ------------------------------------------------------------------------------ leitura de volta

  private void setStatus(TaskId task, TaskStatus status) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement("update public.tasks set status = ? where id = ?")) {
      bind(statement, status.name(), task.value());
      statement.executeUpdate();
    }
  }

  private String assigneeOf(TaskId task) throws SQLException {
    return text("select assignee_identity_id::text from public.tasks where id = ?", task.value())
        .getFirst();
  }

  private long audited(TaskId task, String action) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ? and resource_type = 'task'"
            + " and resource_id = ? and action = ?",
        a.value(),
        task.toString(),
        action);
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      bind(statement, parameters);
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
    }
  }

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      bind(statement, parameters);
      List<String> values = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
      return values;
    }
  }

  private static void bind(PreparedStatement statement, Object... parameters) throws SQLException {
    for (int index = 0; index < parameters.length; index++) {
      statement.setObject(index + 1, parameters[index]);
    }
  }

  private AuthenticatedIdentity person(String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(a, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }
}
