package com.guilhermedosantoss.nexus.projects.application.usecase;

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
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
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
import java.util.concurrent.locks.LockSupport;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * A ordem global de locks emendada em 2026-12-25 (ADR-006: {@code projects → memberships →
 * project_members → tasks}) nos fluxos que gravam tarefas: um membro que sai da organização
 * enquanto é removido de um projeto, e enquanto um projeto com tarefas dele é arquivado. Uma
 * conexão à parte segura a linha de que todos os concorrentes precisam primeiro, o teste espera até
 * o PostgreSQL mostrá-los todos esperando, e a solta; cada disputa tem de terminar sem deadlock,
 * com todo resultado que a ordem permite, e com os invariantes intactos: nenhuma participação nem
 * responsabilidade por tarefa sobrevive à saída, e a falta de responsável em cada tarefa vai para a
 * auditoria exatamente uma vez.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=24")
class TaskLockOrderConcurrencyIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);
  private static final String DONE = "done";

  @Autowired private UnassignProjectMemberUseCase unassign;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase create;
  @Autowired private TaskStore tasks;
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
  private List<TaskId> assigned;

  @BeforeEach
  void aMemberWithTasks() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Ordem de locks");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    member = person("member", MembershipRole.MEMBER);
    project =
        create
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Com tarefas", null))
            .id();
    ProjectFixture.assign(a, project, member.identityId());
    assigned = new ArrayList<>();
    for (int index = 0; index < 3; index++) {
      Task task =
          Task.create(
              a,
              project,
              TaskTitle.of("Tarefa " + index),
              Optional.empty(),
              Optional.of(member.identityId()),
              Optional.empty(),
              owner.identityId());
      transactions.execute(new TenantContext(a, owner.identityId()), () -> tasks.insert(task));
      assigned.add(task.id());
    }
  }

  /**
   * O membro sai da organização enquanto é removido do projeto, os dois esperando pela membership
   * dele: os dois terminam, em qualquer ordem, sem deadlock. Não sobra participação nem
   * responsabilidade por tarefa, e cada tarefa fica sem responsável (com evento de auditoria)
   * exatamente uma vez.
   */
  @RepeatedTest(3)
  void aDepartureAndAParticipantRemovalOfTheSameMemberNeverDeadlock() throws Exception {
    Map<String, Long> outcomes =
        race(
            membershipLock(member.identityId()),
            List.of(
                () ->
                    run(() ->
                        removeMember.execute(
                            new RemoveMemberCommand(
                                resolver.resolve(admin, a), member.identityId()))),
                () ->
                    run(() ->
                        unassign.execute(
                            new ProjectMemberCommand(
                                resolver.resolve(owner, a), project, member.identityId())))),
            "%from public.memberships%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
    assertThat(stillAssigned()).isZero();
    assertThat(participations()).isZero();
    for (TaskId task : assigned) {
      assertThat(unassignmentEvents(task)).as(task.toString()).isEqualTo(1);
    }
  }

  /**
   * O membro sai enquanto um OWNER arquiva o projeto com as tarefas dele; os dois esperam pela
   * membership do OWNER (compartilhada pelo arquivamento, travada para atualização pela
   * administração de membros). Os dois terminam sem deadlock: o projeto termina arquivado, com a
   * vaga devolvida, e as tarefas terminam sem responsável, com um evento cada.
   */
  @RepeatedTest(3)
  void aDepartureAndTheArchiveOfItsProjectNeverDeadlock() throws Exception {
    Map<String, Long> outcomes =
        race(
            membershipLock(owner.identityId()),
            List.of(
                () ->
                    run(() ->
                        removeMember.execute(
                            new RemoveMemberCommand(
                                resolver.resolve(admin, a), member.identityId()))),
                () ->
                    run(() ->
                        archive.execute(
                            new ArchiveProjectCommand(
                                resolver.resolve(owner, a),
                                project,
                                VersionCondition.anyOf(Set.of(0L)))))),
            "%from public.memberships%");

    assertThat(outcomes).containsExactlyEntriesOf(Map.of(DONE, 2L));
    assertThat(ProjectFixture.stored(a, project)).endsWith("|ARCHIVED");
    assertThat(stillAssigned()).isZero();
    for (TaskId task : assigned) {
      assertThat(unassignmentEvents(task)).as(task.toString()).isEqualTo(1);
    }
  }

  // ------------------------------------------------------------------------------------- a disputa

  private static String run(Runnable work) {
    try {
      work.run();
      return DONE;
    } catch (RuntimeException failure) {
      return "unexpected " + failure;
    }
  }

  private String membershipLock(IdentityId person) {
    return "select 1 from public.memberships where tenant_id = '"
        + a.value()
        + "' and identity_id = '"
        + person.value()
        + "' for update";
  }

  private Map<String, Long> race(String lock, List<Callable<String>> contenders, String waiting)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(contenders.size());
    List<Future<String>> results = new ArrayList<>();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement statement = holder.prepareStatement(lock)) {
        statement.executeQuery().close();
      }
      for (Callable<String> contender : contenders) {
        results.add(pool.submit(contender));
      }
      awaitLockWaiters(contenders.size(), waiting);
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

  private static void awaitLockWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (number(
            "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and query like ?",
            waiting)
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contenders never all waited on the lock");
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
    }
  }

  // ------------------------------------------------------------------------------ leitura de volta

  private long stillAssigned() throws SQLException {
    return number(
        "select count(*) from public.tasks where tenant_id = ? and assignee_identity_id = ?",
        a.value(),
        member.identityId().value());
  }

  private long participations() throws SQLException {
    return number(
        "select count(*) from public.project_members where tenant_id = ? and identity_id = ?",
        a.value(),
        member.identityId().value());
  }

  private long unassignmentEvents(TaskId task) throws SQLException {
    return number(
        "select count(*) from public.audit_events where tenant_id = ?"
            + " and action = 'task.unassigned' and resource_id = ?",
        a.value(),
        task.toString());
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
