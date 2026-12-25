package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore.StoredTask;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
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
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The task table and its store (TSK-01) on PostgreSQL, as the runtime role: a task is born TODO at
 * version 0, a change moves the version once and applies only to the version read, and the database
 * refuses whatever would break the integrity between organization, project, creator and assignee,
 * or reach another organization's tasks.
 */
@IntegrationTest
class TaskStoreIntegrationTest {

  private static final String INSUFFICIENT_PRIVILEGE = "42501";
  private static final String FOREIGN_KEY_VIOLATION = "23503";
  private static final String CHECK_VIOLATION = "23514";

  @Autowired private TaskStore tasks;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private IdentityId owner;
  private IdentityId participant;
  private IdentityId bystander;
  private IdentityId ownerOfB;
  private ProjectId project;
  private ProjectId projectOfB;

  @BeforeEach
  void anOrganizationWithAProject() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Tarefas A");
    b = quota.organizationOnFree("Tarefas B");
    owner = member(a, MembershipRole.OWNER);
    participant = member(a, MembershipRole.MEMBER);
    bystander = member(a, MembershipRole.MEMBER);
    ownerOfB = member(b, MembershipRole.OWNER);
    project = ProjectFixture.project(a, owner, "Com tarefas", Instant.now());
    ProjectFixture.assign(a, project, participant);
    projectOfB = ProjectFixture.project(b, ownerOfB, "De B", Instant.now());
  }

  /** A new task: TODO, version 0, the database's time, every optional detail as written. */
  @Test
  void aTaskIsBornTodoAtVersionZero() {
    LocalDate due = LocalDate.of(2027, 2, 28);
    Task created =
        task(a, project, owner, Optional.of(participant), Optional.of(due), "Planejar entrega");

    StoredTask stored = inA(() -> tasks.insert(created));

    assertThat(stored.version()).isZero();
    assertThat(stored.task().status()).isEqualTo(TaskStatus.TODO);
    assertThat(stored.task().assignee()).contains(participant);
    assertThat(stored.task().dueDate()).contains(due);
    assertThat(stored.updatedAt()).isEqualTo(stored.createdAt());
    assertThat(inA(() -> tasks.find(a, created.id())))
        .hasValueSatisfying(found -> assertThat(found.task().title()).isEqualTo(created.title()));
  }

  /**
   * A change applies only to the version read and moves it by exactly one; a stale version writes
   * nothing. The status written is the one the domain decided.
   */
  @Test
  void aChangeAppliesOnlyToTheVersionReadAndMovesItOnce() {
    Task created = task(a, project, owner, Optional.empty(), Optional.empty(), "Revisar");
    inA(() -> tasks.insert(created));
    Task started = created.transitionTo(TaskStatus.IN_PROGRESS).orElseThrow();

    assertThat(inA(() -> tasks.update(started, 0)))
        .hasValueSatisfying(revision -> assertThat(revision.version()).isEqualTo(1));
    assertThat(inA(() -> tasks.update(started, 0))).as("stale version").isEmpty();

    StoredTask stored = inA(() -> tasks.find(a, created.id())).orElseThrow();
    assertThat(stored.version()).isEqualTo(1);
    assertThat(stored.task().status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(stored.updatedAt()).isAfterOrEqualTo(stored.createdAt());
  }

  /**
   * The assignee must take part in this project: a member of the organization who is not a
   * participant, and a participant of another organization's project, are refused by the database.
   */
  @Test
  void onlyAParticipantOfTheProjectCanBeTheAssignee() {
    assertThatThrownBy(() ->
            inA(() ->
                tasks.insert(
                    task(a, project, owner, Optional.of(bystander), Optional.empty(), "X"))))
        .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(FOREIGN_KEY_VIOLATION));
    Task created = task(a, project, owner, Optional.empty(), Optional.empty(), "Sem responsável");
    inA(() -> tasks.insert(created));
    assertThatThrownBy(() -> inA(() -> tasks.update(created.assignTo(bystander).orElseThrow(), 0)))
        .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(FOREIGN_KEY_VIOLATION));
  }

  /**
   * Nothing crosses organizations: from A, a task naming B's project or B's member is refused; B's
   * tasks are neither found nor changed from A.
   */
  @Test
  void aReachesNoTaskOfBAndCannotPointIntoB() {
    Task ofB = task(b, projectOfB, ownerOfB, Optional.empty(), Optional.empty(), "Tarefa de B");
    transactions.execute(context(b), () -> tasks.insert(ofB));

    assertThatThrownBy(() ->
            inA(() ->
                tasks.insert(task(a, projectOfB, owner, Optional.empty(), Optional.empty(), "X"))))
        .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(FOREIGN_KEY_VIOLATION));
    assertThatThrownBy(() ->
            inA(() ->
                tasks.insert(task(a, project, ownerOfB, Optional.empty(), Optional.empty(), "X"))))
        .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(FOREIGN_KEY_VIOLATION));
    assertThat(inA(() -> tasks.find(a, ofB.id()))).isEmpty();
    assertThat(
            inA(() ->
                runtime
                    .sql("update public.tasks set title = 'Tomada' where id = :id")
                    .param("id", ofB.id().value())
                    .update()))
        .isZero();
    assertThat(transactions.execute(context(b), () -> tasks.find(b, ofB.id())))
        .hasValueSatisfying(
            found -> assertThat(found.task().title().value()).isEqualTo("Tarefa de B"));
  }

  /**
   * The runtime role writes only the five changeable columns: the project, the organization, the
   * creator, the version and the timestamps are refused, and so is deleting a task.
   */
  @Test
  void theRuntimeRoleCannotWriteWhatIsNotTheApplications() {
    Task created = task(a, project, owner, Optional.empty(), Optional.empty(), "Protegida");
    inA(() -> tasks.insert(created));
    for (String statement :
        List.of(
            "update public.tasks set project_id = project_id",
            "update public.tasks set tenant_id = tenant_id",
            "update public.tasks set created_by = created_by",
            "update public.tasks set version = 7",
            "update public.tasks set created_at = now(), updated_at = now()",
            "delete from public.tasks",
            "insert into public.tasks (tenant_id, id, project_id, title, created_by, status)"
                + " values ('"
                + a
                + "', gen_random_uuid(), '"
                + project
                + "', 'Feita', '"
                + owner
                + "', 'DONE')")) {
      assertThatThrownBy(() -> inA(() -> runtime.sql(statement).update()))
          .as(statement)
          .satisfies(failure -> assertThat(sqlState(failure)).isEqualTo(INSUFFICIENT_PRIVILEGE));
    }
  }

  /** The constraints mirror the domain, even for a privileged writer. */
  @Test
  void theConstraintsRefuseWhatTheDomainRefuses() throws SQLException {
    Task created = task(a, project, owner, Optional.empty(), Optional.empty(), "Válida");
    inA(() -> tasks.insert(created));
    for (String update :
        List.of(
            "update public.tasks set status = 'ARCHIVED' where id = ?",
            "update public.tasks set title = ' espaço' where id = ?",
            "update public.tasks set title = '' where id = ?",
            "update public.tasks set description = 'linha' || chr(9) || 'tab' where id = ?")) {
      assertThatThrownBy(() -> superuser(update, created.id().value()))
          .as(update)
          .isInstanceOf(SQLException.class)
          .satisfies(failure ->
              assertThat(((SQLException) failure).getSQLState()).isEqualTo(CHECK_VIOLATION));
    }
  }

  /**
   * A participation a task still points to cannot be removed (NO ACTION): the application must
   * unassign the tasks first, with their audit events, instead of the database nulling them
   * silently.
   */
  @Test
  void aParticipationWithAssignedTasksCannotBeRemovedSilently() {
    inA(() ->
        tasks.insert(
            task(a, project, owner, Optional.of(participant), Optional.empty(), "Atribuída")));

    assertThatThrownBy(() -> ProjectFixture.unassign(a, project, participant))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("tasks_assignee_fkey");
  }

  // ------------------------------------------------------------------------------ helpers

  private static Task task(
      TenantId tenant,
      ProjectId target,
      IdentityId creator,
      Optional<IdentityId> assignee,
      Optional<LocalDate> due,
      String title) {
    return Task.create(
        tenant,
        target,
        TaskTitle.of(title),
        TaskDescription.of("Detalhes"),
        assignee,
        due,
        creator);
  }

  private <T> T inA(Supplier<T> work) {
    return transactions.execute(context(a), work);
  }

  private TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, tenant.equals(a) ? owner : ownerOfB);
  }

  private IdentityId member(TenantId tenant, MembershipRole role) {
    IdentityId identity =
        identities
            .register(
                new ExternalIdentity(TestIdentityProvider.ISSUER, "task-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, identity, role);
    return identity;
  }

  private static String sqlState(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof SQLException sql) {
        return sql.getSQLState();
      }
      if (cause instanceof DataAccessException access
          && access.getMostSpecificCause() instanceof SQLException sql) {
        return sql.getSQLState();
      }
    }
    return null;
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
  }
}
