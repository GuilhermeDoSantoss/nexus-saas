package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiter;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.awaitLockWaiters;
import static com.guilhermedosantoss.nexus.testsupport.Concurrently.openConnections;
import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectFixture;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * Criar tarefas sob concorrência (TSK-02): uma criação que disputa com o arquivamento do projeto,
 * uma criação com responsável que disputa com a saída dele, e dez criações no mesmo projeto ao
 * mesmo tempo. Outra conexão segura a linha de que todos precisam primeiro, e o teste espera o
 * PostgreSQL mostrar todos esperando antes de liberá-la; cada asserção aceita exatamente os
 * desfechos que a ordem dos locks permite.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class TaskCreationConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private CreateTaskUseCase create;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase createProject;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private DataSource runtimePool;

  private TenantAccessScenario scenario;
  private TenantId a;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity member;
  private ProjectId project;

  @BeforeEach
  void aProjectWithAParticipant() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Corrida tarefas");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    ProjectFixture.assign(a, project, member.identityId());
  }

  /**
   * Uma criação e o arquivamento do projeto, os dois esperando pelo projeto, em qualquer ordem: o
   * arquivamento primeiro recusa a criação (409, nenhuma tarefa); a criação primeiro é confirmada
   * antes do arquivamento, que então consegue (uma tarefa). Nada do que fica gravado mostra qual
   * foi confirmado primeiro: {@code created_at} e {@code archived_at} são os dois {@code now()}, o
   * início de cada transação e não o commit dela, então não são comparados. A ordem em si é provada
   * por {@link #aCreationQueuedBehindTheArchiveIsRefused()}.
   */
  @RepeatedTest(3)
  void aTaskIsNeverCreatedInAnAlreadyArchivedProject() throws Exception {
    Map<String, Long> outcomes =
        race(
            projectRow(),
            List.of(
                () -> run(() -> create.execute(command(Optional.empty()))),
                () ->
                    run(() ->
                        archive.execute(
                            new ArchiveProjectCommand(
                                resolver.resolve(admin, a),
                                project,
                                VersionCondition.anyOf(Set.of(0L)))))),
            "%from public.projects p%");

    assertThat(ProjectFixture.stored(a, project)).endsWith("|ARCHIVED");
    if (outcomes.containsKey(ProjectArchivedException.class.getSimpleName())) {
      assertThat(tasks()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(tasks()).isEqualTo(1);
    }
  }

  /**
   * Uma criação que atribui a tarefa ao membro disputa com a saída dele, as duas esperando pela
   * membership dele: a saída primeiro recusa o responsável (422); a criação primeiro é desatribuída
   * pela saída, com auditoria. Nos dois casos, nenhuma tarefa fica atribuída a quem saiu.
   */
  @RepeatedTest(3)
  void aDepartedMemberIsNeverLeftAsAssignee() throws Exception {
    Map<String, Long> outcomes =
        race(
            membershipRow(member.identityId()),
            List.of(
                () -> run(() -> create.execute(command(Optional.of(member.identityId())))),
                () ->
                    run(() ->
                        removeMember.execute(
                            new RemoveMemberCommand(
                                resolver.resolve(admin, a), member.identityId())))),
            "%from public.memberships%");

    assertThat(
            number(
                "select count(*) from public.tasks where tenant_id = ? and assignee_identity_id = ?",
                a.value(),
                member.identityId().value()))
        .isZero();
    if (outcomes.containsKey(TaskAssigneeNotParticipantException.class.getSimpleName())) {
      assertThat(tasks()).isZero();
    } else {
      assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
      assertThat(
              number(
                  "select count(*) from public.audit_events where tenant_id = ?"
                      + " and action = 'task.unassigned'",
                  a.value()))
          .isEqualTo(1);
    }
  }

  /**
   * O arquivamento entra na fila do projeto primeiro, e a criação depois dele. O PostgreSQL concede
   * o projeto ao arquivamento primeiro, então a criação, que espera pelo projeto com o lock
   * compartilhado dela, o lê arquivado e é recusada (409). Sem aquele lock a criação não esperaria,
   * leria o projeto ainda ativo e entraria nele depois do arquivamento.
   */
  @RepeatedTest(3)
  void aCreationQueuedBehindTheArchiveIsRefused() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      projectRow().hold(holder);
      Future<String> archiving =
          pool.submit(() ->
              run(() ->
                  archive.execute(
                      new ArchiveProjectCommand(
                          resolver.resolve(admin, a),
                          project,
                          VersionCondition.anyOf(Set.of(0L))))));
      awaitLockWaiter("%from public.projects p%");
      Future<String> creating =
          pool.submit(() -> run(() -> create.execute(command(Optional.empty()))));
      awaitLockWaiters(2, "%from public.projects p%", List.of(archiving, creating));
      holder.rollback();

      assertThat(archiving.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(DONE);
      assertThat(creating.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS))
          .isEqualTo(ProjectArchivedException.class.getSimpleName());
    } finally {
      pool.shutdownNow();
    }
    assertThat(tasks()).isZero();
  }

  /** Dez criações no mesmo projeto ao mesmo tempo: o lock compartilhado deixa todas passarem. */
  @RepeatedTest(3)
  void tenCreationsInTheSameProjectAllSucceed() throws Exception {
    List<Callable<String>> contenders = new ArrayList<>();
    for (int index = 0; index < 10; index++) {
      contenders.add(() -> run(() -> create.execute(command(Optional.empty()))));
    }

    Map<String, Long> outcomes = race(projectRow(), contenders, "%from public.projects p%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 10L));
    assertThat(tasks()).isEqualTo(10);
    assertThat(
            number(
                "select count(*) from public.audit_events where tenant_id = ?"
                    + " and action = 'task.created'",
                a.value()))
        .isEqualTo(10);
  }

  // ------------------------------------------------------------------------------------- a corrida

  private CreateTaskCommand command(Optional<IdentityId> assignee) {
    return new CreateTaskCommand(
        resolver.resolve(owner, a), project, "Concorrente", null, assignee, Optional.empty());
  }

  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (ProjectArchivedException | TaskAssigneeNotParticipantException expected) {
      return expected.getClass().getSimpleName();
    } catch (RuntimeException other) {
      return "unexpected " + other;
    }
  }

  private Map<String, Long> race(
      ContestedRow lock, List<Callable<String>> contenders, String waiting) throws Exception {
    openConnections(runtimePool, contenders.size());
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      lock.hold(holder);
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitLockWaiters(contenders.size(), waiting, results);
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

  /**
   * A linha de que todos precisam primeiro, presa com {@code FOR UPDATE} por outra conexão até o
   * teste liberá-la. A instrução é constante e os identificadores são parâmetros.
   */
  private record ContestedRow(String sql, Object... parameters) {

    void hold(Connection holder) throws SQLException {
      try (PreparedStatement statement = holder.prepareStatement(sql)) {
        for (int index = 0; index < parameters.length; index++) {
          statement.setObject(index + 1, parameters[index]);
        }
        statement.executeQuery().close();
      }
    }
  }

  // --------------------------------------------------------------------------------------- relendo

  private long tasks() throws SQLException {
    return number("select count(*) from public.tasks where project_id = ?", project.value());
  }

  private static long number(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      try (ResultSet rows = statement.executeQuery()) {
        rows.next();
        return rows.getLong(1);
      }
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
