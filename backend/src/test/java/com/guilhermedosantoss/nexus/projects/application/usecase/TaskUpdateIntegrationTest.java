package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.ChangeMemberRoleCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.ChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultChangeMemberRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.IssuedInvitationRevocation;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.InvalidTaskTransitionException;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipRoleChangedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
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
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Mudar tarefas (TSK-03) e a regra do VIEWER no PostgreSQL, como a role de runtime, pelo
 * resolvedor, pela matriz, pelos locks, pela mudança de papel e pela trilha de auditoria reais. A
 * organização A tem um membro de cada papel; do projeto participam o MANAGER, os dois MEMBERs e o
 * VIEWER; de um projeto arquivado também participa o primeiro MEMBER; a organização B tem a mesma
 * pessoa como MEMBER do próprio projeto.
 */
@IntegrationTest
class TaskUpdateIntegrationTest {

  @Autowired private CreateTaskUseCase create;
  @Autowired private UpdateTaskUseCase update;
  @Autowired private ChangeMemberRoleUseCase changeRole;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private PermissionGuard guard;
  @Autowired private ProjectRevisions projectRevisions;
  @Autowired private ProjectAssignments assignments;
  @Autowired private TaskStore taskStore;
  @Autowired private LockMemberPairUseCase memberPair;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private IssuedInvitationRevocation invitationRevocation;
  @Autowired private MembershipRoleChangedHandler roleChanged;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity colleague;
  private AuthenticatedIdentity viewer;
  private ProjectId project;
  private ProjectId archived;
  private ProjectId projectOfB;

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Alterar tarefas A");
    b = quota.organizationOnFree("Alterar tarefas B");
    owner = person(a, "owner", MembershipRole.OWNER);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    colleague = person(a, "colleague", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    scenario.grant(b, member.identityId(), MembershipRole.MEMBER);
    project = ProjectFixture.project(a, owner.identityId(), "Em andamento", Instant.now());
    archived = ProjectFixture.project(a, owner.identityId(), "Encerrado", Instant.now());
    projectOfB = ProjectFixture.project(b, member.identityId(), "De B", Instant.now());
    for (AuthenticatedIdentity participant : List.of(manager, member, colleague, viewer)) {
      ProjectFixture.assign(a, project, participant.identityId());
    }
    ProjectFixture.assign(a, archived, member.identityId());
  }

  // --------------------------------------------------------------------------------------- mudança

  /**
   * O MANAGER participante muda todas as partes de uma vez: uma versão, um evento por tipo de
   * mudança, com o MANAGER como autor; o prazo (GOV-13) é definido e depois removido com {@code
   * null}.
   */
  @Test
  void anAssignedManagerChangesEveryPart() throws SQLException {
    TaskId task = task(project, "Planejar", Optional.empty());

    TaskDetails changed =
        update.execute(
            new UpdateTaskCommand(
                resolver.resolve(manager, a),
                project,
                task,
                FieldChange.to("  Planejar   sprint "),
                FieldChange.to("Escopo"),
                Optional.of(TaskStatus.IN_PROGRESS),
                FieldChange.to(member.identityId()),
                FieldChange.to(LocalDate.of(2027, 2, 28)),
                at(0)));

    assertThat(changed.title()).isEqualTo("Planejar sprint");
    assertThat(changed.status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(changed.assignee()).contains(member.identityId());
    assertThat(changed.dueDate()).contains(LocalDate.of(2027, 2, 28));
    assertThat(changed.version()).isEqualTo(1);
    assertThat(actions(task))
        .containsExactlyInAnyOrder(
            "task.created", "task.updated", "task.status_changed", "task.assigned");
    assertThat(actors(task, "task.assigned")).containsExactly(manager.identityId().toString());

    TaskDetails withoutDate = change(owner, task, 1, due(null));
    assertThat(withoutDate.dueDate()).isEmpty();
    assertThat(withoutDate.version()).isEqualTo(2);
  }

  /**
   * O MEMBER responsável muda a situação da própria tarefa, inclusive para concluí-la e reabri-la,
   * e mais nada; outro MEMBER do projeto e o VIEWER não mudam nada.
   */
  @Test
  void theResponsibleMemberMovesOnlyTheStatus() throws SQLException {
    TaskId task = task(project, "Executar", Optional.of(member.identityId()));

    change(member, task, 0, status(TaskStatus.IN_PROGRESS));
    change(member, task, 1, status(TaskStatus.DONE));
    TaskDetails reopened = change(member, task, 2, status(TaskStatus.IN_PROGRESS));

    assertThat(reopened.status()).isEqualTo(TaskStatus.IN_PROGRESS);
    assertThat(actions(task)).contains("task.completed", "task.reopened");
    assertThatThrownBy(() -> change(member, task, 3, title("Outro título")))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> change(member, task, 3, assignee(colleague.identityId())))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> change(colleague, task, 3, status(TaskStatus.BLOCKED)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThatThrownBy(() -> change(viewer, task, 3, status(TaskStatus.BLOCKED)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(version(task)).isEqualTo(3);
  }

  /** Um participante VIEWER é recusado como responsável na criação e na atribuição (422). */
  @Test
  void aViewerIsNeverMadeResponsible() throws SQLException {
    assertThatThrownBy(() -> task(project, "Para o leitor", Optional.of(viewer.identityId())))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);
    TaskId task = task(project, "Sem responsável", Optional.empty());

    assertThatThrownBy(() -> change(owner, task, 0, assignee(viewer.identityId())))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);
    assertThatThrownBy(() -> change(owner, task, 0, assignee(new IdentityId(UUID.randomUUID()))))
        .isInstanceOf(TaskAssigneeNotParticipantException.class);
    assertThat(assigneeOf(task)).isNull();
    assertThat(version(task)).isZero();
  }

  /**
   * As recusas dentro da transação deixam a tarefa como estava: projeto arquivado (409), uma
   * passagem que a máquina de estados proíbe (409), uma versão velha (412), uma tarefa de outro
   * projeto (404).
   */
  @Test
  void refusalsChangeNothing() throws SQLException {
    TaskId task = task(project, "Intocada", Optional.empty());
    TaskId inArchived = task(archived, "Arquivada", Optional.empty());
    ProjectFixture.archive(a, archived);

    assertThatThrownBy(() -> change(owner, archived, inArchived, 0, title("Tarde")))
        .isInstanceOf(ProjectArchivedException.class);
    assertThatThrownBy(() -> change(owner, task, 0, status(TaskStatus.DONE)))
        .isInstanceOf(InvalidTaskTransitionException.class);
    assertThatThrownBy(() -> change(owner, task, 7, title("Velha")))
        .isInstanceOf(StaleTaskVersionException.class);
    assertThatThrownBy(() ->
            update.execute(
                new UpdateTaskCommand(
                    resolver.resolve(owner, a),
                    archived,
                    task,
                    FieldChange.to("Rota errada"),
                    FieldChange.keep(),
                    Optional.empty(),
                    FieldChange.keep(),
                    FieldChange.keep(),
                    at(0))))
        .as("a task of another project is not found, even through an archived project's route")
        .isInstanceOf(TaskNotFoundException.class);
    assertThatThrownBy(() -> change(owner, ProjectFixture.unknown(), task, 0, title("Outra")))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(version(task)).isZero();
    assertThat(version(inArchived)).isZero();

    TaskDetails same = change(owner, task, 0, title("Intocada"));
    assertThat(same.version()).as("no change, no version").isZero();
    assertThat(actions(task)).containsExactly("task.created");
  }

  // ----------------------------------------------------------------------------- a regra do VIEWER

  /**
   * Rebaixar o MEMBER para VIEWER deixa as tarefas abertas dele, em projetos ativos, sem
   * responsável, cada uma com um evento com o OWNER como autor; as concluídas e canceladas, a do
   * projeto arquivado e a da organização B o mantêm. Uma promoção posterior não devolve nada.
   */
  @Test
  void aDemotionToViewerReleasesOpenWorkOnly() throws SQLException {
    IdentityId held = member.identityId();
    TaskId todo = task(project, "A fazer", Optional.of(held));
    TaskId doing = task(project, "Fazendo", Optional.of(held));
    TaskId blocked = task(project, "Travada", Optional.of(held));
    TaskId done = task(project, "Feita", Optional.of(held));
    TaskId canceled = task(project, "Cancelada", Optional.of(held));
    TaskId frozen = task(archived, "Congelada", Optional.of(held));
    TaskId otherOrganization = taskOfB(held);
    setStatus(doing, TaskStatus.IN_PROGRESS);
    setStatus(blocked, TaskStatus.BLOCKED);
    setStatus(done, TaskStatus.DONE);
    setStatus(canceled, TaskStatus.CANCELED);
    ProjectFixture.archive(a, archived);

    changeRole.execute(
        new ChangeMemberRoleCommand(resolver.resolve(owner, a), held, MembershipRole.VIEWER));

    for (TaskId open : List.of(todo, doing, blocked)) {
      assertThat(assigneeOf(open)).isNull();
      assertThat(actors(open, "task.unassigned")).containsExactly(owner.identityId().toString());
    }
    for (TaskId kept : List.of(done, canceled, frozen)) {
      assertThat(assigneeOf(kept)).isEqualTo(held.toString());
    }
    assertThat(assigneeOfB(otherOrganization)).isEqualTo(held.toString());

    changeRole.execute(
        new ChangeMemberRoleCommand(resolver.resolve(owner, a), held, MembershipRole.MEMBER));
    assertThat(assigneeOf(todo)).as("promotion restores nothing").isNull();
  }

  /**
   * Uma tarefa encerrada de um membro que virou VIEWER mantém o histórico dela, mas não pode ser
   * reaberta com ele (422); reabrir sem responsável, ou com um elegível, no mesmo pedido, dá certo.
   */
  @Test
  void reopeningJudgesTheKeptAssigneeAgain() throws SQLException {
    TaskId task = task(project, "Entregue", Optional.of(member.identityId()));
    setStatus(task, TaskStatus.DONE);
    changeRole.execute(
        new ChangeMemberRoleCommand(
            resolver.resolve(owner, a), member.identityId(), MembershipRole.VIEWER));
    long version = version(task);
    assertThat(assigneeOf(task)).isEqualTo(member.identityId().toString());

    assertThatThrownBy(() -> change(owner, task, version, status(TaskStatus.IN_PROGRESS)))
        .isInstanceOf(TaskAssigneeNotEligibleException.class);

    TaskDetails reopened =
        update.execute(
            new UpdateTaskCommand(
                resolver.resolve(owner, a),
                project,
                task,
                FieldChange.keep(),
                FieldChange.keep(),
                Optional.of(TaskStatus.IN_PROGRESS),
                FieldChange.to(colleague.identityId()),
                FieldChange.keep(),
                at(version)));
    assertThat(reopened.assignee()).contains(colleague.identityId());
    assertThat(actions(task)).contains("task.reopened", "task.assigned");
  }

  /**
   * Uma falha do lado das tarefas derruba a mudança de papel: o papel e todas as tarefas ficam como
   * estavam.
   */
  @Test
  void aFailedReleaseRollsTheRoleChangeBack() throws SQLException {
    TaskId task = task(project, "Protegida", Optional.of(member.identityId()));
    MembershipRoleChangedHandler failing =
        (context, changed, previous, current) -> {
          roleChanged.roleChanged(context, changed, previous, current);
          throw new IllegalStateException("task side failure injected after the unassignment");
        };
    ChangeMemberRoleUseCase failingChange =
        new DefaultChangeMemberRoleUseCase(
            guard, transactions, memberships, audit, invitationRevocation, failing);

    assertThatThrownBy(() ->
            failingChange.execute(
                new ChangeMemberRoleCommand(
                    resolver.resolve(owner, a), member.identityId(), MembershipRole.VIEWER)))
        .isInstanceOf(IllegalStateException.class);

    assertThat(assigneeOf(task)).isEqualTo(member.identityId().toString());
    assertThat(
            text(
                "select role from public.memberships where tenant_id = ? and identity_id = ?",
                a.value(),
                member.identityId().value()))
        .containsExactly("MEMBER");
    assertThat(actions(task)).containsExactly("task.created");
  }

  /** Uma falha de auditoria desfaz a mudança da tarefa: nenhuma versão, nenhum campo mudou. */
  @Test
  void anAuditFailureRollsTheTaskChangeBack() throws SQLException {
    TaskId task = task(project, "Auditada", Optional.empty());
    UpdateTaskUseCase failing =
        new DefaultUpdateTaskUseCase(
            guard,
            transactions,
            projectRevisions,
            assignments,
            taskStore,
            memberPair,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit failure injected after the insert");
            });

    assertThatThrownBy(() ->
            failing.execute(
                new UpdateTaskCommand(
                    resolver.resolve(owner, a),
                    project,
                    task,
                    FieldChange.to("Nunca"),
                    FieldChange.keep(),
                    Optional.of(TaskStatus.IN_PROGRESS),
                    FieldChange.keep(),
                    FieldChange.keep(),
                    at(0))))
        .isInstanceOf(IllegalStateException.class);

    assertThat(version(task)).isZero();
    assertThat(text("select title || '|' || status from public.tasks where id = ?", task.value()))
        .containsExactly("Auditada|TODO");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private TaskId task(ProjectId target, String title, Optional<IdentityId> assignee) {
    return create
        .execute(
            new CreateTaskCommand(
                resolver.resolve(owner, a), target, title, null, assignee, Optional.empty()))
        .id();
  }

  // Uma tarefa da organização B, da mesma pessoa, inserida diretamente (um MEMBER de B não cria
  // tarefa); a pessoa participa do projeto de B.
  private TaskId taskOfB(IdentityId assignee) throws SQLException {
    ProjectFixture.assign(b, projectOfB, assignee);
    UUID id = UUID.randomUUID();
    execute(
        "insert into public.tasks (tenant_id, id, project_id, title, assignee_identity_id,"
            + " created_by) values (?, ?, ?, 'De B', ?, ?)",
        b.value(),
        id,
        projectOfB.value(),
        assignee.value(),
        assignee.value());
    return new TaskId(id);
  }

  private TaskDetails change(AuthenticatedIdentity caller, TaskId task, long version, Part part) {
    return change(caller, project, task, version, part);
  }

  private TaskDetails change(
      AuthenticatedIdentity caller, ProjectId target, TaskId task, long version, Part part) {
    return update.execute(
        new UpdateTaskCommand(
            resolver.resolve(caller, a),
            target,
            task,
            part.title(),
            FieldChange.keep(),
            part.status(),
            part.assignee(),
            part.due(),
            at(version)));
  }

  private record Part(
      FieldChange<String> title,
      Optional<TaskStatus> status,
      FieldChange<IdentityId> assignee,
      FieldChange<LocalDate> due) {}

  private static Part title(String value) {
    return new Part(
        FieldChange.to(value), Optional.empty(), FieldChange.keep(), FieldChange.keep());
  }

  private static Part status(TaskStatus value) {
    return new Part(FieldChange.keep(), Optional.of(value), FieldChange.keep(), FieldChange.keep());
  }

  private static Part assignee(IdentityId value) {
    return new Part(
        FieldChange.keep(), Optional.empty(), FieldChange.to(value), FieldChange.keep());
  }

  private static Part due(LocalDate value) {
    return new Part(
        FieldChange.keep(), Optional.empty(), FieldChange.keep(), FieldChange.to(value));
  }

  private static VersionCondition at(long version) {
    return VersionCondition.anyOf(Set.of(version));
  }

  private void setStatus(TaskId task, TaskStatus status) throws SQLException {
    execute("update public.tasks set status = ? where id = ?", status.name(), task.value());
  }

  private long version(TaskId task) throws SQLException {
    return Long.parseLong(
        text("select version::text from public.tasks where id = ?", task.value()).getFirst());
  }

  private String assigneeOf(TaskId task) throws SQLException {
    return text(
            "select assignee_identity_id::text from public.tasks where tenant_id = ? and id = ?",
            a.value(),
            task.value())
        .getFirst();
  }

  private String assigneeOfB(TaskId task) throws SQLException {
    return text(
            "select assignee_identity_id::text from public.tasks where tenant_id = ? and id = ?",
            b.value(),
            task.value())
        .getFirst();
  }

  private List<String> actions(TaskId task) throws SQLException {
    return text(
        "select action from public.audit_events where tenant_id = ? and resource_type = 'task'"
            + " and resource_id = ? order by occurred_at, action",
        a.value(),
        task.toString());
  }

  private List<String> actors(TaskId task, String action) throws SQLException {
    return text(
        "select actor_identity_id::text from public.audit_events where tenant_id = ?"
            + " and resource_type = 'task' and resource_id = ? and action = ?",
        a.value(),
        task.toString(),
        action);
  }

  private AuthenticatedIdentity person(TenantId tenant, String label, MembershipRole role) {
    String subject = label + "-" + UUID.randomUUID();
    IdentityId identity =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, identity, role);
    return new AuthenticatedIdentity(identity, TestIdentityProvider.ISSUER, subject);
  }

  private static void execute(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      statement.executeUpdate();
    }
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
