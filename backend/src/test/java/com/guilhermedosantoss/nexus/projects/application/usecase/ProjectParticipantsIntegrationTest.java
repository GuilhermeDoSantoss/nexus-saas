package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.dto.RemoveMemberCommand;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.DefaultRemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.IssuedInvitationRevocation;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMemberPairUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.RemoveMemberUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectMembersQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectsQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMemberCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectAssignments;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MembershipEndedHandler;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Os participantes do projeto (PRJ-05) no PostgreSQL, como a role de runtime, pelo resolvedor, pela
 * matriz, pelo lock do projeto, pelo lock do par de memberships e pela trilha de auditoria reais; e
 * o fim de uma membership ({@code ACC-02}) removendo toda participação (GOV-05 Q6). Todo resultado
 * é lido de volta como o superusuário: as linhas de {@code project_members}, os eventos de
 * auditoria e o que cada pessoa pode ler.
 *
 * <p>A organização A tem um membro de cada papel e um projeto que o OWNER dela criou pela criação
 * real (OWNER participante). A B tem o próprio OWNER e um membro próprio.
 */
@IntegrationTest
class ProjectParticipantsIntegrationTest {

  private static final String ASSIGNED = AuditAction.PROJECT_MEMBER_ASSIGNED.code();
  private static final String UNASSIGNED = AuditAction.PROJECT_MEMBER_UNASSIGNED.code();

  @Autowired private AssignProjectMemberUseCase assign;
  @Autowired private UnassignProjectMemberUseCase unassign;
  @Autowired private ListProjectMembersUseCase listMembers;
  @Autowired private CreateProjectUseCase create;
  @Autowired private GetProjectUseCase get;
  @Autowired private ListProjectsUseCase listProjects;
  @Autowired private RemoveMemberUseCase removeMember;
  @Autowired private ProjectRevisions revisions;
  @Autowired private ProjectAssignments assignments;
  @Autowired private LockMemberPairUseCase memberPair;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private RecordAuditEventUseCase audit;
  @Autowired private IssuedInvitationRevocation invitationRevocation;
  @Autowired private PermissionGuard guard;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private TenantAccessResolver resolver;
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
  private AuthenticatedIdentity ownerOfB;
  private AuthenticatedIdentity memberOfB;
  private ProjectId project;

  @BeforeEach
  void organizations() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Equipe A");
    b = quota.organizationOnFree("Equipe B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
    memberOfB = person(b, "member-b", MembershipRole.MEMBER);
    project =
        create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Equipe", null)).id();
  }

  // -------------------------------------------------------------------------------------- inclusão

  /**
   * OWNER, ADMIN e um MANAGER participante incluem: uma linha, um evento com quem incluiu como
   * autor, e a pessoa incluída agora pode ler o projeto. Incluir de novo não muda nada.
   */
  @Test
  void managersAssignAndTheAssignedMemberSeesTheProject() throws SQLException {
    ProjectFixture.assign(a, project, manager.identityId());
    List<AuthenticatedIdentity> targets = List.of(member, viewer, admin);
    List<AuthenticatedIdentity> assigners = List.of(owner, admin, manager);
    for (int index = 0; index < assigners.size(); index++) {
      AuthenticatedIdentity target = targets.get(index);
      if (target == admin) {
        // O ADMIN lê todos os projetos; a participação não acrescenta nada ao que ele vê.
        assertThat(readAs(target)).isTrue();
      } else {
        assertThatThrownBy(() -> readAs(target)).isInstanceOf(ProjectNotFoundException.class);
      }
      assign.execute(command(assigners.get(index), target));
      assign.execute(command(assigners.get(index), target));

      assertThat(assigned(project, target)).isTrue();
      assertThat(readAs(target)).isTrue();
      assertThat(actors(ASSIGNED, project, target))
          .containsExactly(assigners.get(index).identityId().toString());
    }
  }

  /** Remover uma participação oculta o projeto de novo; removê-la duas vezes não muda nada. */
  @Test
  void unassigningHidesTheProjectAgain() throws SQLException {
    assign.execute(command(owner, member));
    assertThat(readAs(member)).isTrue();

    unassign.execute(command(admin, member));
    unassign.execute(command(admin, member));

    assertThat(assigned(project, member)).isFalse();
    assertThatThrownBy(() -> readAs(member)).isInstanceOf(ProjectNotFoundException.class);
    assertThat(actors(UNASSIGNED, project, member)).containsExactly(admin.identityId().toString());
  }

  /**
   * MEMBER e VIEWER não administram os participantes de projeto nenhum, nem participando (403,
   * antes de qualquer transação); um MANAGER que não participa não vê o projeto (404); um projeto
   * de outra organização e um desconhecido não são encontrados. Nada é gravado em nenhum caso.
   */
  @Test
  void callersWhoMayNotManageMembersChangeNothing() throws SQLException {
    ProjectFixture.assign(a, project, member.identityId());
    ProjectFixture.assign(a, project, viewer.identityId());
    for (AuthenticatedIdentity refused : List.of(member, viewer)) {
      assertThatThrownBy(() -> assign.execute(command(refused, admin)))
          .isInstanceOf(PermissionDeniedException.class);
      assertThatThrownBy(() -> unassign.execute(command(refused, owner)))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThatThrownBy(() -> assign.execute(command(manager, member)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() ->
            assign.execute(
                new ProjectMemberCommand(
                    resolver.resolve(ownerOfB, b), project, memberOfB.identityId())))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() ->
            assign.execute(
                new ProjectMemberCommand(
                    resolver.resolve(owner, a), ProjectFixture.unknown(), member.identityId())))
        .isInstanceOf(ProjectNotFoundException.class);

    assertThat(rows(project)).containsExactlyInAnyOrder(owner, member, viewer);
    assertThat(eventsOf(project)).isZero();
  }

  /**
   * FR-PRJ-06 e invariante I7: só um membro ativo desta organização pode ser incluído. Um membro
   * revogado, um de outra organização e uma identidade desconhecida são recusados do mesmo jeito, e
   * nada é gravado; a foreign key composta recusaria uma linha entre organizações mesmo sem a
   * conferência.
   */
  @Test
  void onlyActiveMembersOfTheOrganizationCanBeAssigned() throws SQLException {
    TenantAccessScenario.revoke(a, viewer.identityId());
    for (IdentityId ineligible :
        List.of(viewer.identityId(), memberOfB.identityId(), new IdentityId(UUID.randomUUID()))) {
      assertThatThrownBy(() ->
              assign.execute(
                  new ProjectMemberCommand(resolver.resolve(owner, a), project, ineligible)))
          .isInstanceOf(ProjectMemberNotFoundException.class);
    }
    assertThat(rows(project)).containsExactly(owner);
    assertThat(eventsOf(project)).isZero();
    assertThatThrownBy(() -> ProjectFixture.assign(a, project, memberOfB.identityId()))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("project_members_membership_fkey");
  }

  /**
   * Um projeto arquivado é só de leitura (FR-PRJ-08): incluir e remover respondem {@code 409}, e
   * nada muda, enquanto os participantes dele continuam sendo listados.
   */
  @Test
  void anArchivedProjectKeepsItsMembersAndRefusesChanges() throws SQLException {
    assign.execute(command(owner, member));
    ProjectFixture.archive(a, project);

    assertThatThrownBy(() -> assign.execute(command(owner, viewer)))
        .isInstanceOf(ProjectArchivedException.class);
    assertThatThrownBy(() -> unassign.execute(command(owner, member)))
        .isInstanceOf(ProjectArchivedException.class);

    assertThat(rows(project)).containsExactlyInAnyOrder(owner, member);
    assertThat(page(owner, PageRequest.first(10)).items()).hasSize(2);
  }

  /**
   * Nenhuma participação é protegida (aprovado em 2026-12-25): quem criou o projeto pode ser
   * removido, e um MANAGER pode remover a si mesmo, perdendo o projeto já na requisição seguinte.
   * Só a participação sai: created_by e o histórico de auditoria ficam, e OWNER e ADMIN continuam
   * lendo o projeto, então ele nunca fica órfão.
   */
  @Test
  void theCreatorAndTheCallerItselfCanBeRemoved() throws SQLException {
    ProjectFixture.assign(a, project, manager.identityId());

    unassign.execute(command(admin, owner));
    unassign.execute(command(manager, manager));

    assertThat(rows(project)).isEmpty();
    assertThatThrownBy(() -> readAs(manager)).isInstanceOf(ProjectNotFoundException.class);
    assertThat(readAs(owner)).isTrue();
    assertThat(readAs(admin)).isTrue();
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Equipe|-|0|ACTIVE");
    // Só a participação sai: o autor e o histórico ficam como estavam.
    assertThat(text("select created_by::text from public.projects where id = ?", project.value()))
        .containsExactly(owner.identityId().toString());
    assertThat(
            text(
                "select string_agg(action, ' ' order by occurred_at, id) from public.audit_events"
                    + " where tenant_id = ? and resource_id in (?, ?, ?)",
                a.value(),
                project.toString(),
                project + ":" + owner.identityId(),
                project + ":" + manager.identityId()))
        .containsExactly("project.created project.member_unassigned project.member_unassigned");
  }

  // ---------------------------------------------------------------------------- novas conferências

  /**
   * O papel de quem chama é lido de novo, travado, na transação: um MANAGER revogado depois de a
   * requisição dele ser resolvida recebe {@code 404 tenant.not_found}; um rebaixado para MEMBER
   * recebe {@code 403}.
   */
  @Test
  void aRoleLostAfterResolutionIsCaughtInTheTransaction() throws SQLException {
    ProjectFixture.assign(a, project, manager.identityId());
    TenantAccess resolved = resolver.resolve(manager, a);
    TenantAccessScenario.changeRole(a, manager.identityId(), "MEMBER");
    assertThatThrownBy(
            () -> assign.execute(new ProjectMemberCommand(resolved, project, member.identityId())))
        .isInstanceOf(PermissionDeniedException.class);

    TenantAccess revoked = resolver.resolve(admin, a);
    TenantAccessScenario.revoke(a, admin.identityId());
    assertThatThrownBy(
            () -> assign.execute(new ProjectMemberCommand(revoked, project, member.identityId())))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(rows(project)).containsExactlyInAnyOrder(owner, manager);
  }

  /** A trilha de auditoria falha depois de a linha ser gravada: a inclusão é desfeita. */
  @Test
  void aFailingAuditUndoesTheAssignment() throws SQLException {
    AssignProjectMemberUseCase failing =
        new DefaultAssignProjectMemberUseCase(
            guard,
            transactions,
            revisions,
            assignments,
            memberPair,
            membershipRole,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit store unavailable");
            });

    assertThatThrownBy(() -> failing.execute(command(owner, member)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(rows(project)).containsExactly(owner);
    assertThat(eventsOf(project)).isZero();
  }

  // ----------------------------------------------------------------------------------------- saída

  /**
   * GOV-05 Q6: remover um membro da organização remove as participações dele em todo projeto,
   * inclusive os arquivados, na mesma transação, cada uma com um evento de auditoria com o
   * administrador como autor. Quando a mesma membership volta a ficar ativa (a transição que um
   * convite novo faz, ACC-04), a pessoa não vê projeto antigo nenhum: começa do nada.
   */
  @Test
  void aMemberWhoLeavesAndReturnsGetsNoOldProjectBack() throws SQLException {
    ProjectId archived =
        create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Antigo", null)).id();
    assign.execute(command(owner, member));
    assign.execute(
        new ProjectMemberCommand(resolver.resolve(owner, a), archived, member.identityId()));
    ProjectFixture.archive(a, archived);
    ProjectId untouched =
        create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Outro", null)).id();

    removeMember.execute(new RemoveMemberCommand(resolver.resolve(admin, a), member.identityId()));

    assertThat(rows(project)).containsExactly(owner);
    assertThat(rows(archived)).containsExactly(owner);
    assertThat(rows(untouched)).containsExactly(owner);
    assertThat(actors(UNASSIGNED, project, member)).containsExactly(admin.identityId().toString());
    assertThat(actors(UNASSIGNED, archived, member)).containsExactly(admin.identityId().toString());

    reactivate(a, member.identityId(), "MANAGER");
    assertThatThrownBy(() -> readAs(member)).isInstanceOf(ProjectNotFoundException.class);
    assertThat(
            listProjects
                .execute(new ListProjectsQuery(resolver.resolve(member, a), PageRequest.first(50)))
                .projects())
        .as("the returning member lists no project at all")
        .isEmpty();
  }

  /** A limpeza na saída falha: a própria remoção é desfeita, inclusive as participações. */
  @Test
  void aFailingDepartureCleanupUndoesTheRemoval() throws SQLException {
    assign.execute(command(owner, member));
    MembershipEndedHandler failingHandler =
        (context, departed) -> {
          assignments.unassignEverywhere(context.tenantId(), departed);
          throw new IllegalStateException("cleanup failure injected after the delete");
        };
    RemoveMemberUseCase failingRemoval =
        new DefaultRemoveMemberUseCase(
            guard, transactions, memberships, audit, invitationRevocation, failingHandler);

    assertThatThrownBy(() ->
            failingRemoval.execute(
                new RemoveMemberCommand(resolver.resolve(admin, a), member.identityId())))
        .isInstanceOf(IllegalStateException.class);
    assertThat(rows(project)).containsExactlyInAnyOrder(owner, member);
    assertThat(readAs(member)).isTrue();
  }

  /** Uma saída na organização B deixa A intacta, mesmo para uma pessoa que é das duas. */
  @Test
  void aDepartureTouchesOnlyItsOrganization() throws SQLException {
    scenario.grant(b, member.identityId(), MembershipRole.MEMBER);
    assign.execute(command(owner, member));

    removeMember.execute(
        new RemoveMemberCommand(resolver.resolve(ownerOfB, b), member.identityId()));

    assertThat(rows(project)).containsExactlyInAnyOrder(owner, member);
    assertThat(readAs(member)).isTrue();
  }

  // -------------------------------------------------------------------------------------- listagem

  /**
   * Quem lê o projeto lista os participantes dele na ordem da identidade, página a página, sem
   * falha nem repetição; quem não o lê recebe {@code 404}.
   */
  @Test
  void readersListTheMembersPageByPage() throws SQLException {
    for (AuthenticatedIdentity target : List.of(admin, manager, member, viewer)) {
      assign.execute(command(owner, target));
    }
    KeysetSlice<ProjectMember> first = page(viewer, PageRequest.first(2));
    KeysetSlice<ProjectMember> second =
        page(viewer, new PageRequest<>(first.continueAfter(ProjectMember::identityId), 2));
    KeysetSlice<ProjectMember> third =
        page(viewer, new PageRequest<>(second.continueAfter(ProjectMember::identityId), 2));

    // O texto canônico em minúsculas segue a mesma ordem do uuid no PostgreSQL (por bytes).
    List<String> listed =
        Stream.of(first, second, third)
            .flatMap(slice -> slice.items().stream())
            .map(listedMember -> listedMember.identityId().toString())
            .toList();
    assertThat(listed)
        .isSorted()
        .containsExactlyInAnyOrder(
            Stream.of(owner, admin, manager, member, viewer)
                .map(person -> person.identityId().toString())
                .toArray(String[]::new));
    assertThat(first.hasNext()).isTrue();
    assertThat(third.hasNext()).isFalse();

    unassign.execute(command(owner, viewer));
    assertThatThrownBy(() -> page(viewer, PageRequest.first(10)))
        .isInstanceOf(ProjectNotFoundException.class);
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private ProjectMemberCommand command(AuthenticatedIdentity caller, AuthenticatedIdentity target) {
    return new ProjectMemberCommand(resolver.resolve(caller, a), project, target.identityId());
  }

  private boolean readAs(AuthenticatedIdentity reader) {
    return get.execute(new GetProjectQuery(resolver.resolve(reader, a), project)) != null;
  }

  private KeysetSlice<ProjectMember> page(
      AuthenticatedIdentity reader, PageRequest<IdentityId> request) {
    return listMembers.execute(
        new ListProjectMembersQuery(resolver.resolve(reader, a), project, request));
  }

  private boolean assigned(ProjectId target, AuthenticatedIdentity person) throws SQLException {
    return rows(target).contains(person);
  }

  private List<AuthenticatedIdentity> rows(ProjectId target) throws SQLException {
    List<String> ids =
        text(
            "select identity_id::text from public.project_members"
                + " where tenant_id = ? and project_id = ?",
            a.value(),
            target.value());
    return Stream.of(owner, admin, manager, member, viewer, ownerOfB, memberOfB)
        .filter(person -> ids.contains(person.identityId().toString()))
        .toList();
  }

  private List<String> actors(String action, ProjectId target, AuthenticatedIdentity person)
      throws SQLException {
    return text(
        "select actor_identity_id::text from public.audit_events"
            + " where tenant_id = ? and action = ? and resource_type = 'project_member'"
            + " and resource_id = ?",
        a.value(),
        action,
        target + ":" + person.identityId());
  }

  private long eventsOf(ProjectId target) throws SQLException {
    return Long.parseLong(
        text(
                "select count(*)::text from public.audit_events where tenant_id = ?"
                    + " and resource_type = 'project_member' and resource_id like ?",
                a.value(),
                target + ":%")
            .getFirst());
  }

  // A transição de REVOKED para ACTIVE que um convite novo faz na mesma linha (ACC-04).
  private static void reactivate(TenantId tenant, IdentityId person, String role)
      throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            connection.prepareStatement(
                "update public.memberships set status = 'ACTIVE', role = ?"
                    + " where tenant_id = ? and identity_id = ? and status = 'REVOKED'")) {
      statement.setString(1, role);
      statement.setObject(2, tenant.value());
      statement.setObject(3, person.value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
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
