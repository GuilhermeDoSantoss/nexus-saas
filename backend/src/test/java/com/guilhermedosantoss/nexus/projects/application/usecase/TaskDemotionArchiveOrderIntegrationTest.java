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
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/**
 * O arquivamento de um projeto e o rebaixamento para VIEWER do responsável por uma tarefa dele, em
 * todas as ordens ({@code TSK-03}, {@code TSK-04}). Cada cenário fixa o entrelaçamento com uma
 * linha segura por uma conexão à parte e confere em {@code pg_stat_activity} que um concorrente de
 * fato espera antes do passo seguinte, então o resultado é o mesmo em toda execução.
 *
 * <p><b>Por que estes dois nunca travam em deadlock (ADR-006).</b> O arquivamento obtém {@code
 * usage → projects →} a membership de quem arquiva com {@code FOR SHARE}; o rebaixamento obtém as
 * memberships com {@code FOR UPDATE} (autor, alvo e todo OWNER) e depois grava as tarefas, lendo os
 * projetos sem travá-los. O rebaixamento nunca espera por algo que o arquivamento segure, então a
 * única espera possível é a do arquivamento, atrás do rebaixamento, e nenhum ciclo pode se formar.
 *
 * <p><b>O que os resultados têm de mostrar.</b> As duas operações sempre dão certo. Uma tarefa de
 * um projeto arquivado antes do rebaixamento mantém o responsável (projetos arquivados são só de
 * leitura); uma de um projeto ainda ativo quando o rebaixamento roda o perde, com o evento {@code
 * task.unassigned}, mesmo que o arquivamento confirme logo depois. Nenhuma tarefa aberta de um
 * projeto que termina ativo fica com um VIEWER.
 */
@IntegrationTest
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=12")
class TaskDemotionArchiveOrderIntegrationTest {

  private static final Duration WAIT_LIMIT = Duration.ofSeconds(30);

  @Autowired private CreateProjectUseCase createProject;
  @Autowired private AssignProjectMemberUseCase assignMember;
  @Autowired private CreateTaskUseCase createTask;
  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private ChangeMemberRoleUseCase changeRole;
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
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private ProjectId project;
  private TaskId task;

  /** Um projeto com um MANAGER e um MEMBER, e uma tarefa aberta do MEMBER. */
  @BeforeEach
  void anOpenTaskHeldByAMember() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Ordem arquivo");
    owner = person("owner", MembershipRole.OWNER);
    admin = person("admin", MembershipRole.ADMIN);
    manager = person("manager", MembershipRole.MANAGER);
    member = person("member", MembershipRole.MEMBER);
    project =
        createProject
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Disputado", null))
            .id();
    for (AuthenticatedIdentity participant : List.of(manager, member)) {
      assignMember.execute(
          new ProjectMemberCommand(resolver.resolve(owner, a), project, participant.identityId()));
    }
    task =
        createTask
            .execute(
                new CreateTaskCommand(
                    resolver.resolve(owner, a),
                    project,
                    "Aberta",
                    null,
                    Optional.of(member.identityId()),
                    Optional.empty()))
            .id();
  }

  /**
   * Arquivamento confirmado primeiro: o rebaixamento deixa a tarefa do projeto arquivado com o
   * responsável dela.
   */
  @RepeatedTest(3)
  void anArchiveCommittedBeforeTheDemotionKeepsTheTask() throws SQLException {
    archiveAs(manager);
    demote();

    assertThat(outcome()).isEqualTo("ARCHIVED|" + member.identityId() + "|unassigned events: 0");
  }

  /**
   * Rebaixamento confirmado primeiro: a tarefa perde o responsável, com evento de auditoria, e o
   * arquivamento dá certo.
   */
  @RepeatedTest(3)
  void aDemotionCommittedBeforeTheArchiveReleasesTheTask() throws SQLException {
    demote();
    archiveAs(manager);

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
  }

  /**
   * O rebaixamento é parado na linha da tarefa (já segura as memberships); o arquivamento, feito
   * por um MANAGER cuja membership o rebaixamento não trava, roda do começo à confirmação nesse
   * meio-tempo: nada de que ele precisa está seguro. Solto, o rebaixamento termina. O PostgreSQL
   * relê a linha da tarefa pela qual o rebaixamento esperou, mas não o projeto que ele juntou a
   * partir do retrato dele, que ainda o mostrava ACTIVE: a tarefa é liberada, com evento de
   * auditoria, num projeto arquivado um instante antes. É coerente com a regra (nenhum VIEWER fica
   * com trabalho aberto de um projeto ativo) e com os projetos arquivados só de leitura a partir da
   * confirmação do arquivamento.
   */
  @RepeatedTest(3)
  void anArchiveCommittingWhileTheDemotionWaitsDoesNotBlockIt() throws Exception {
    ExecutorService pool = Executors.newSingleThreadExecutor();
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      hold(holder, "select 1 from public.tasks where tenant_id = ? and id = ? for update", task);
      Future<?> demotion = pool.submit(this::demote);
      awaitWaiters(1, "%update public.tasks%");

      archiveAs(manager);
      assertThat(projectStatus())
          .as("the archive committed while the demotion waited")
          .isEqualTo("ARCHIVED");

      holder.rollback();
      demotion.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
  }

  /**
   * O rebaixamento é parado na linha da tarefa segurando as memberships, inclusive a de todo OWNER;
   * um arquivamento feito pelo OWNER então espera pela membership dele, atrás do rebaixamento.
   * Solto, o rebaixamento confirma primeiro (o projeto ainda ACTIVE: a tarefa é liberada), e depois
   * o arquivamento. A única espera é a do arquivamento, que é a ordem que a ADR-006 permite; sem
   * deadlock.
   */
  @RepeatedTest(3)
  void anArchiveByAnOwnerWaitsBehindTheDemotion() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      hold(holder, "select 1 from public.tasks where tenant_id = ? and id = ? for update", task);
      Future<?> demotion = pool.submit(this::demote);
      awaitWaiters(1, "%update public.tasks%");
      Future<?> archiving = pool.submit(() -> archiveAs(owner));
      awaitWaiters(1, "%from public.memberships%");
      assertThat(projectStatus()).as("the archive is waiting, not done").isEqualTo("ACTIVE");

      holder.rollback();
      demotion.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
      archiving.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }

    assertThat(outcome()).isEqualTo("ARCHIVED|-|unassigned events: 1");
    assertThat(
            text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'project.archived'",
                a.value()))
        .containsExactly("1");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private void demote() {
    changeRole.execute(
        new ChangeMemberRoleCommand(
            resolver.resolve(admin, a), member.identityId(), MembershipRole.VIEWER));
  }

  private void archiveAs(AuthenticatedIdentity archiver) {
    archive.execute(
        new ArchiveProjectCommand(
            resolver.resolve(archiver, a), project, VersionCondition.anyOf(Set.of(0L))));
  }

  // A situação do projeto, o responsável pela tarefa e quantas vezes ela ficou sem responsável na
  // auditoria.
  private String outcome() throws SQLException {
    return projectStatus()
        + "|"
        + text(
                "select coalesce(assignee_identity_id::text, '-') from public.tasks where id = ?",
                task.value())
            .getFirst()
        + "|unassigned events: "
        + text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and action = 'task.unassigned' and resource_id = ?",
                a.value(),
                task.toString())
            .getFirst();
  }

  private String projectStatus() throws SQLException {
    return text("select status from public.projects where id = ?", project.value()).getFirst();
  }

  private void hold(Connection holder, String sql, TaskId row) throws SQLException {
    try (PreparedStatement statement = holder.prepareStatement(sql)) {
      statement.setObject(1, a.value());
      statement.setObject(2, row.value());
      statement.executeQuery().close();
    }
  }

  private static void awaitWaiters(int expected, String waiting) throws SQLException {
    long deadline = System.nanoTime() + WAIT_LIMIT.toNanos();
    while (Long.parseLong(
            text(
                    "select count(*)::text from pg_stat_activity where wait_event_type = 'Lock'"
                        + " and query like ?",
                    waiting)
                .getFirst())
        < expected) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("The contender never waited on the lock: " + waiting);
      }
      LockSupport.parkNanos(Duration.ofMillis(10).toNanos());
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

  private static List<String> text(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      List<String> values = new ArrayList<>();
      try (ResultSet rows = statement.executeQuery()) {
        while (rows.next()) {
          values.add(rows.getString(1));
        }
      }
      return values;
    }
  }
}
