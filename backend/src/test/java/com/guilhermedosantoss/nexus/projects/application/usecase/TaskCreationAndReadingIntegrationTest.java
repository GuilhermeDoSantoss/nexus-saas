package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateTaskCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.GetTaskQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListTasksQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Criar, listar e ler tarefas (TSK-02) no PostgreSQL, como a role de runtime, pelo resolvedor, pela
 * matriz, pelo lock compartilhado do projeto, pelo lock do par de memberships e pela trilha de
 * auditoria reais. A organização A tem um membro de cada papel; do projeto participam o MANAGER, o
 * MEMBER e o VIEWER; de outro projeto de A ninguém participa; a organização B tem o próprio.
 */
@IntegrationTest
class TaskCreationAndReadingIntegrationTest {

  @Autowired private CreateTaskUseCase create;
  @Autowired private ListTasksUseCase list;
  @Autowired private GetTaskUseCase get;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private TenantId b;
  private AuthenticatedIdentity owner;
  private AuthenticatedIdentity admin;
  private AuthenticatedIdentity manager;
  private AuthenticatedIdentity member;
  private AuthenticatedIdentity viewer;
  private AuthenticatedIdentity outsider;
  private AuthenticatedIdentity ownerOfB;
  private ProjectId project;
  private ProjectId hidden;
  private ProjectId projectOfB;

  @BeforeEach
  void organizations() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Tarefas HTTP A");
    b = quota.organizationOnFree("Tarefas HTTP B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    outsider = person(a, "outsider", MembershipRole.MEMBER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
    project = ProjectFixture.project(a, owner.identityId(), "Com equipe", Instant.now());
    hidden = ProjectFixture.project(a, owner.identityId(), "Sem equipe", Instant.now());
    projectOfB = ProjectFixture.project(b, ownerOfB.identityId(), "De B", Instant.now());
    for (AuthenticatedIdentity participant : List.of(manager, member, viewer)) {
      ProjectFixture.assign(a, project, participant.identityId());
    }
  }

  // --------------------------------------------------------------------------------------- criação

  /**
   * OWNER, ADMIN e o MANAGER participante criam: TODO, versão 0, quem chama como autor, o
   * responsável e o prazo como pedidos, um evento {@code task.created} com quem criou como autor.
   */
  @Test
  void managersCreateTasksBornTodo() throws SQLException {
    LocalDate due = LocalDate.of(2027, 4, 30);
    for (AuthenticatedIdentity creator : List.of(owner, admin, manager)) {
      TaskDetails created =
          create.execute(
              command(
                  creator, project, "Tarefa", Optional.of(member.identityId()), Optional.of(due)));

      assertThat(created.status()).isEqualTo(TaskStatus.TODO);
      assertThat(created.version()).isZero();
      assertThat(created.createdBy()).isEqualTo(creator.identityId());
      assertThat(created.assignee()).contains(member.identityId());
      assertThat(created.dueDate()).contains(due);
      assertThat(
              text(
                  "select actor_identity_id::text from public.audit_events where tenant_id = ?"
                      + " and action = 'task.created' and resource_type = 'task' and resource_id = ?",
                  a.value(),
                  created.id().toString()))
          .containsExactly(creator.identityId().toString());
    }
  }

  /**
   * MEMBER e VIEWER não criam tarefa, nem no projeto deles (403); um MANAGER que não participa do
   * projeto não o vê (404); um projeto desconhecido e um de outra organização não são encontrados.
   */
  @Test
  void callersWhoMayNotCreateTasksCreateNothing() throws SQLException {
    for (AuthenticatedIdentity refused : List.of(member, viewer)) {
      assertThatThrownBy(() -> create.execute(command(refused, project, "X")))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThatThrownBy(() -> create.execute(command(manager, hidden, "X")))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() -> create.execute(command(owner, ProjectFixture.unknown(), "X")))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() -> create.execute(command(owner, projectOfB, "X")))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(tasksOf(project) + tasksOf(hidden)).isZero();
  }

  /** Um projeto arquivado não recebe tarefa nova (409). */
  @Test
  void anArchivedProjectTakesNoTask() throws SQLException {
    ProjectFixture.archive(a, project);

    assertThatThrownBy(() -> create.execute(command(owner, project, "Tarde demais")))
        .isInstanceOf(ProjectArchivedException.class);
    assertThat(tasksOf(project)).isZero();
  }

  /**
   * FR-TSK-03: o responsável tem de participar do projeto com uma membership ativa. Um membro da
   * organização fora do projeto, um participante revogado, uma identidade desconhecida e o OWNER de
   * B são recusados (422); nada é gravado.
   */
  @Test
  void onlyAnActiveParticipantCanBeTheAssignee() throws SQLException {
    TenantAccessScenario.revoke(a, viewer.identityId());
    for (IdentityId ineligible :
        List.of(
            outsider.identityId(),
            viewer.identityId(),
            new IdentityId(UUID.randomUUID()),
            ownerOfB.identityId())) {
      assertThatThrownBy(() ->
              create.execute(
                  command(owner, project, "X", Optional.of(ineligible), Optional.empty())))
          .isInstanceOf(TaskAssigneeNotParticipantException.class);
    }
    assertThat(tasksOf(project)).isZero();
  }

  /**
   * O papel é lido de novo, travado: um MANAGER rebaixado depois da resolução recebe 403, um
   * revogado, 404.
   */
  @Test
  void aRoleLostAfterResolutionIsCaughtInTheTransaction() throws SQLException {
    TenantAccess demoted = resolver.resolve(manager, a);
    TenantAccessScenario.changeRole(a, manager.identityId(), "MEMBER");
    assertThatThrownBy(() -> create.execute(command(demoted, project, "X")))
        .isInstanceOf(PermissionDeniedException.class);

    TenantAccess revoked = resolver.resolve(admin, a);
    TenantAccessScenario.revoke(a, admin.identityId());
    assertThatThrownBy(() -> create.execute(command(revoked, project, "X")))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(tasksOf(project)).isZero();
  }

  // --------------------------------------------------------------------------------------- leitura

  /**
   * Quem lê o projeto lista e lê as tarefas dele: OWNER e ADMIN sempre, MANAGER, MEMBER e VIEWER
   * quando participam. Um projeto oculto responde 404 nos dois casos; uma tarefa de outro projeto
   * da mesma organização não é encontrada pela rota deste.
   */
  @Test
  void readersOfTheProjectListAndReadItsTasks() {
    TaskDetails created = create.execute(command(owner, project, "Visível"));
    TaskDetails elsewhere = create.execute(command(owner, hidden, "Em outro projeto"));

    for (AuthenticatedIdentity reader : List.of(owner, admin, manager, member, viewer)) {
      assertThat(page(reader, project, TaskFilter.none(), PageRequest.first(10)).items())
          .extracting(TaskDetails::id)
          .containsExactly(created.id());
      assertThat(get.execute(new GetTaskQuery(resolver.resolve(reader, a), project, created.id())))
          .isEqualTo(created);
    }
    for (AuthenticatedIdentity unassigned : List.of(manager, member, viewer)) {
      assertThatThrownBy(() -> page(unassigned, hidden, TaskFilter.none(), PageRequest.first(10)))
          .isInstanceOf(ProjectNotFoundException.class);
      assertThatThrownBy(() ->
              get.execute(
                  new GetTaskQuery(resolver.resolve(unassigned, a), hidden, elsewhere.id())))
          .isInstanceOf(ProjectNotFoundException.class);
    }
    assertThatThrownBy(() ->
            get.execute(new GetTaskQuery(resolver.resolve(owner, a), project, elsewhere.id())))
        .isInstanceOf(TaskNotFoundException.class);
    assertThatThrownBy(() ->
            get.execute(new GetTaskQuery(resolver.resolve(owner, a), project, TaskId.generate())))
        .isInstanceOf(TaskNotFoundException.class);
  }

  /**
   * As páginas vão da mais nova para a mais antiga, com empates pelo identificador, sem falha nem
   * repetição; os filtros são parte da mesma consulta, então uma página filtrada fica cheia mesmo
   * com outras tarefas no meio.
   */
  @Test
  void pagesAreCompleteAndFiltersApplyInsideTheQuery() throws SQLException {
    List<TaskId> mine = new ArrayList<>();
    for (int index = 0; index < 7; index++) {
      create.execute(command(owner, project, "Outra " + index));
      mine.add(
          create
              .execute(
                  command(
                      owner,
                      project,
                      "Minha " + index,
                      Optional.of(member.identityId()),
                      Optional.empty()))
              .id());
    }
    sameCreationTime(project);

    List<TaskId> listed = new ArrayList<>();
    Optional<TaskCursor> after = Optional.empty();
    do {
      KeysetSlice<TaskDetails> slice =
          page(
              member,
              project,
              new TaskFilter(Optional.empty(), Optional.of(member.identityId())),
              new PageRequest<>(after, 3));
      assertThat(slice.items()).hasSizeLessThanOrEqualTo(3);
      if (slice.hasNext()) {
        assertThat(slice.items()).hasSize(3);
      }
      slice.items().forEach(task -> listed.add(task.id()));
      after = slice.continueAfter(task -> new TaskCursor(task.createdAt(), task.id()));
    } while (after.isPresent());

    assertThat(listed).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(mine);
    assertThat(listed)
        .as("ties on the creation time are broken by identifier, descending")
        .isSortedAccordingTo((x, y) -> y.value().toString().compareTo(x.value().toString()));
    assertThat(
            page(
                    owner,
                    project,
                    new TaskFilter(Optional.of(TaskStatus.DONE), Optional.empty()),
                    PageRequest.first(10))
                .items())
        .isEmpty();
    assertThat(
            page(
                    owner,
                    project,
                    new TaskFilter(Optional.of(TaskStatus.TODO), Optional.empty()),
                    PageRequest.first(100))
                .items())
        .hasSize(14);
  }

  /** Um projeto arquivado continua listando e lendo as tarefas dele. */
  @Test
  void anArchivedProjectStillListsItsTasks() throws SQLException {
    TaskDetails created = create.execute(command(owner, project, "Antes do arquivo"));
    ProjectFixture.archive(a, project);

    assertThat(page(viewer, project, TaskFilter.none(), PageRequest.first(10)).items())
        .extracting(TaskDetails::id)
        .containsExactly(created.id());
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private CreateTaskCommand command(AuthenticatedIdentity caller, ProjectId target, String title) {
    return command(caller, target, title, Optional.empty(), Optional.empty());
  }

  private CreateTaskCommand command(
      AuthenticatedIdentity caller,
      ProjectId target,
      String title,
      Optional<IdentityId> assignee,
      Optional<LocalDate> due) {
    return new CreateTaskCommand(resolver.resolve(caller, a), target, title, null, assignee, due);
  }

  private static CreateTaskCommand command(TenantAccess access, ProjectId target, String title) {
    return new CreateTaskCommand(access, target, title, null, Optional.empty(), Optional.empty());
  }

  private KeysetSlice<TaskDetails> page(
      AuthenticatedIdentity reader,
      ProjectId target,
      TaskFilter filter,
      PageRequest<TaskCursor> request) {
    return list.execute(new ListTasksQuery(resolver.resolve(reader, a), target, filter, request));
  }

  // Força instantes de criação iguais, para a ordem ter de recorrer ao identificador.
  private void sameCreationTime(ProjectId target) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "update public.tasks set created_at = timestamptz '2026-12-25 12:00:00+00',"
                    + " updated_at = timestamptz '2026-12-25 12:00:00+00'"
                    + " where tenant_id = ? and project_id = ?")) {
      statement.setObject(1, a.value());
      statement.setObject(2, target.value());
      statement.executeUpdate();
    }
  }

  private long tasksOf(ProjectId target) throws SQLException {
    return Long.parseLong(
        text("select count(*)::text from public.tasks where project_id = ?", target.value())
            .getFirst());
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
