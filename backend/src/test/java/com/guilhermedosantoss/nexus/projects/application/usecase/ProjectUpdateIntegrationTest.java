package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.assignments;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.domain.project.InvalidProjectDescriptionException;
import com.guilhermedosantoss.nexus.projects.domain.project.InvalidProjectNameException;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectArchivedException;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.PreconditionRequiredException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;

/**
 * Mudar o nome e a descrição de um projeto (PRJ-03, FR-PRJ-05) no PostgreSQL, como a role de
 * runtime, pelo resolvedor, pela matriz de permissões, pelo lock do projeto, pelo lock da
 * membership e pela trilha de auditoria reais. Toda conferência do resultado lê as tabelas de volta
 * como o superusuário: nome, descrição, versão, situação, eventos de auditoria, participações e o
 * contador de uso.
 *
 * <p>A organização A tem um membro de cada papel e um projeto criado pelo OWNER dela pela criação
 * real (versão 0, contador 1, o OWNER participante). As participações dos outros membros são
 * preparadas diretamente ({@link ProjectFixture}), porque administrar participantes é o assunto de
 * {@code ProjectParticipantsIntegrationTest}.
 */
@IntegrationTest
class ProjectUpdateIntegrationTest {

  private static final String UPDATED = AuditAction.PROJECT_UPDATED.code();

  @Autowired private UpdateProjectUseCase update;
  @Autowired private GetProjectUseCase get;
  @Autowired private CreateProjectUseCase create;
  @Autowired private ProjectRevisions revisions;
  @Autowired private LockMembershipRoleUseCase membershipRole;
  @Autowired private RecordAuditEventUseCase audit;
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
  private ProjectId project;

  @BeforeEach
  void anOrganizationWithAProject() {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    ProjectQuotaScenario quota = new ProjectQuotaScenario(scenario, startFreePlan);
    a = quota.organizationOnFree("Alteracao A");
    b = quota.organizationOnFree("Alteracao B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
    project =
        create
            .execute(new CreateProjectCommand(resolver.resolve(owner, a), "Original", "Descricao"))
            .id();
  }

  // ------------------------------------------------------------------------------------- quem muda

  /**
   * Cenários 1 a 3: OWNER e ADMIN mudam um projeto de que participam (OWNER) ou não (ADMIN); um
   * MANAGER participante também o muda. Cada mudança avança a versão em exatamente um, grava os
   * valores e deixa um evento {@code project.updated} com quem mudou como autor.
   */
  @Test
  void ownerAdminAndAnAssignedManagerChangeTheProject() throws SQLException {
    ProjectFixture.assign(a, project, manager.identityId());
    long version = 0;
    for (AuthenticatedIdentity changer : List.of(owner, admin, manager)) {
      ProjectDetails changed =
          update.execute(
              command(changer, FieldChange.to("Por " + changer.subject()), keep(), version));
      version++;

      assertThat(changed.version()).isEqualTo(version);
      assertThat(changed.name()).isEqualTo("Por " + changer.subject());
      assertThat(changed.updatedAt()).isAfterOrEqualTo(changed.createdAt());
      assertThat(ProjectFixture.stored(a, project))
          .isEqualTo("Por " + changer.subject() + "|Descricao|" + version + "|ACTIVE");
      assertThat(
              text(
                  "select actor_identity_id::text from public.audit_events"
                      + " where tenant_id = ? and action = ? and resource_id = ?"
                      + " order by occurred_at desc, id desc limit 1",
                  a.value(),
                  UPDATED,
                  project.toString()))
          .containsExactly(changer.identityId().toString());
    }
    assertThat(ProjectFixture.audited(a, project, UPDATED)).isEqualTo(3);
    assertQuotaAndAssignmentsUntouched(2);
  }

  /**
   * Cenários 4 a 6: um MANAGER que não participa do projeto não pode vê-lo, então a mudança
   * responde como se ele não existisse; MEMBER e VIEWER não podem mudar projeto nenhum,
   * participando ou não.
   */
  @Test
  void anUnassignedManagerAMemberAndAViewerChangeNothing() throws SQLException {
    assertThatThrownBy(() -> update.execute(command(manager, FieldChange.to("X"), keep(), 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    ProjectFixture.assign(a, project, member.identityId());
    ProjectFixture.assign(a, project, viewer.identityId());
    for (AuthenticatedIdentity refused : List.of(member, viewer)) {
      assertThatThrownBy(() -> update.execute(command(refused, FieldChange.to("X"), keep(), 0)))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertUnchanged();
    assertQuotaAndAssignmentsUntouched(3);
  }

  /** Cenário 22: um projeto de outra organização não pode ser alcançado por A, nem o de A por B. */
  @Test
  void aProjectOfAnotherOrganizationIsNotFound() throws SQLException {
    ProjectId ofB = ProjectFixture.project(b, ownerOfB.identityId(), "De B", Instant.now());
    assertThatThrownBy(() ->
            update.execute(
                new UpdateProjectCommand(
                    resolver.resolve(owner, a), ofB, FieldChange.to("Tomado"), keep(), version(0))))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() ->
            update.execute(
                new UpdateProjectCommand(
                    resolver.resolve(ownerOfB, b),
                    project,
                    FieldChange.to("Tomado"),
                    keep(),
                    version(0))))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(ProjectFixture.stored(b, ofB)).isEqualTo("De B|-|0|ACTIVE");
    assertUnchanged();
  }

  // ------------------------------------------------------------------------------------- os campos

  /**
   * Cenários 7 a 9: só o nome, depois só a descrição, depois a remoção da descrição; todo campo
   * deixado de fora mantém o valor gravado.
   */
  @Test
  void eachFieldChangesAloneAndOmittedFieldsAreKept() throws SQLException {
    update.execute(command(owner, FieldChange.to("Novo nome"), keep(), 0));
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Novo nome|Descricao|1|ACTIVE");

    update.execute(command(owner, keep(), FieldChange.to("Nova descricao"), 1));
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Novo nome|Nova descricao|2|ACTIVE");

    update.execute(command(owner, keep(), FieldChange.to(null), 2));
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Novo nome|-|3|ACTIVE");
    assertThat(ProjectFixture.audited(a, project, UPDATED)).isEqualTo(3);
  }

  /** Cenários 10 e 11: um nome inválido ou removido, ou uma descrição inválida, não muda nada. */
  @Test
  void invalidFieldsAreRefusedBeforeAnyWrite() throws SQLException {
    assertThatThrownBy(() -> update.execute(command(owner, FieldChange.to("   "), keep(), 0)))
        .isInstanceOf(InvalidProjectNameException.class);
    assertThatThrownBy(() -> update.execute(command(owner, FieldChange.to(null), keep(), 0)))
        .isInstanceOf(InvalidProjectNameException.class);
    assertThatThrownBy(
            () -> update.execute(command(owner, keep(), FieldChange.to("x".repeat(2001)), 0)))
        .isInstanceOf(InvalidProjectDescriptionException.class);
    assertUnchanged();
  }

  /**
   * Uma edição que não muda nada (o mesmo nome depois da normalização, a mesma descrição) não é uma
   * revisão: responde o projeto atual, não avança versão nenhuma e não registra evento.
   */
  @Test
  void anEditThatChangesNothingMovesNoVersion() throws SQLException {
    ProjectDetails same =
        update.execute(
            command(owner, FieldChange.to("  Original  "), FieldChange.to("Descricao"), 0));

    assertThat(same.version()).isZero();
    assertThat(same.name()).isEqualTo("Original");
    assertUnchanged();
  }

  // --------------------------------------------------------------------------------------- versões

  /**
   * Cenários 13 a 18, 26: sem uma precondição, {@code 428}; com uma velha, {@code 412}; nada se
   * mexe em nenhum dos dois casos. Com a versão atual, a mudança é gravada, e a leitura seguinte
   * mostra a versão nova, a que a resposta citou.
   */
  @Test
  void theVersionGuardsEveryChange() throws SQLException {
    assertThatThrownBy(() ->
            update.execute(
                new UpdateProjectCommand(
                    resolver.resolve(owner, a),
                    project,
                    FieldChange.to("Sem versao"),
                    keep(),
                    VersionCondition.absent())))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(() -> update.execute(command(owner, FieldChange.to("Velha"), keep(), 7)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertUnchanged();

    ProjectDetails changed = update.execute(command(owner, FieldChange.to("Atual"), keep(), 0));
    ProjectDetails read = get.execute(new GetProjectQuery(resolver.resolve(admin, a), project));
    assertThat(changed.version()).isEqualTo(1).isEqualTo(read.version());
    assertThat(read.name()).isEqualTo("Atual");
  }

  /**
   * O banco é dono da versão: seja o que for que uma atualização grave nela (aqui, alguém com
   * privilégios que define 99), o trigger grava a versão anterior mais um e um novo instante de
   * mudança.
   */
  @Test
  void theDatabaseMovesTheVersionWhateverAWriterSets() throws SQLException {
    superuser(
        "update public.projects set name = 'Direto', version = 99 where tenant_id = ? and id = ?",
        a.value(),
        project.value());
    assertThat(ProjectFixture.version(a, project)).isEqualTo(1);
    assertThat(
            text(
                "select (updated_at > created_at)::text from public.projects where id = ?",
                project.value()))
        .containsExactly("true");
  }

  /**
   * A garantia do próprio armazenamento, à parte do lock de linha que o caso de uso também obtém:
   * uma atualização a partir de uma versão que não está mais gravada não grava nada e relata isso.
   * Junto com o lock, é o que impede uma mudança de sobrescrever outra em silêncio (qualquer um dos
   * dois bastaria; os dois são mantidos).
   */
  @Test
  void theStoreComparesTheVersionInTheUpdateItself() throws SQLException {
    TenantAccess access = resolver.resolve(owner, a);
    Project stale =
        Project.stored(
            a,
            project,
            ProjectName.of("Sobrescrita"),
            Optional.empty(),
            ProjectStatus.ACTIVE,
            owner.identityId());

    assertThat(transactions.execute(access.context(), () -> revisions.revise(stale, 5))).isEmpty();
    assertUnchanged();
    assertThat(transactions.execute(access.context(), () -> revisions.revise(stale, 0)))
        .hasValueSatisfying(revision -> assertThat(revision.version()).isEqualTo(1));
  }

  // ---------------------------------------------------------------------------- novas conferências

  /**
   * Cenários 20 e 21: o papel é lido de novo, travado, dentro da transação. Um MANAGER revogado
   * depois de a requisição dele ser resolvida recebe {@code 404 tenant.not_found}; um rebaixado
   * para MEMBER recebe {@code 403}; um OWNER rebaixado para um MANAGER que não participa não vê
   * mais o projeto.
   */
  @Test
  void aRoleLostAfterResolutionIsCaughtInTheTransaction() throws SQLException {
    ProjectFixture.assign(a, project, manager.identityId());

    TenantAccess revoked = resolver.resolve(manager, a);
    TenantAccessScenario.revoke(a, manager.identityId());
    assertThatThrownBy(() -> update.execute(command(revoked, FieldChange.to("R"), keep(), 0)))
        .isInstanceOf(TenantNotFoundException.class);

    TenantAccess adminBefore = resolver.resolve(admin, a);
    changeRole(a, admin.identityId(), "MEMBER");
    ProjectFixture.assign(a, project, admin.identityId());
    assertThatThrownBy(() -> update.execute(command(adminBefore, FieldChange.to("M"), keep(), 0)))
        .isInstanceOf(PermissionDeniedException.class);

    TenantAccess ownerBefore = resolver.resolve(owner, a);
    changeRole(a, owner.identityId(), "MANAGER");
    ProjectFixture.unassign(a, project, owner.identityId());
    assertThatThrownBy(() -> update.execute(command(ownerBefore, FieldChange.to("O"), keep(), 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertUnchanged();
  }

  /** Um projeto arquivado recusa qualquer mudança (FR-PRJ-08), com qualquer versão. */
  @Test
  void anArchivedProjectRefusesChanges() throws SQLException {
    ProjectFixture.archive(a, project);
    long archivedVersion = ProjectFixture.version(a, project);

    assertThatThrownBy(
            () -> update.execute(command(owner, FieldChange.to("Depois"), keep(), archivedVersion)))
        .isInstanceOf(ProjectArchivedException.class);
    assertThat(ProjectFixture.stored(a, project))
        .isEqualTo("Original|Descricao|" + archivedVersion + "|ARCHIVED");
    assertThat(ProjectFixture.audited(a, project, UPDATED)).isZero();
  }

  // ----------------------------------------------------------------------------------- atomicidade

  /**
   * Cenários 23 e 26: a trilha de auditoria falha depois de a atualização ser gravada. A transação
   * é desfeita inteira: nome, descrição e versão são os anteriores, não existe evento, e a próxima
   * mudança a partir da mesma versão dá certo.
   */
  @Test
  void aFailingAuditUndoesTheChange() throws SQLException {
    UpdateProjectUseCase failingAudit =
        new DefaultUpdateProjectUseCase(
            guard,
            transactions,
            revisions,
            membershipRole,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit store unavailable");
            });

    assertThatThrownBy(
            () -> failingAudit.execute(command(owner, FieldChange.to("Perdido"), keep(), 0)))
        .isInstanceOf(IllegalStateException.class);
    assertUnchanged();

    update.execute(command(owner, FieldChange.to("Depois da falha"), keep(), 0));
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Depois da falha|Descricao|1|ACTIVE");
  }

  /**
   * Cenário 24: uma organização no limite do plano continua mudando os projetos dela: uma mudança
   * não é uma criação, e o contador não se mexe.
   */
  @Test
  void anOrganizationAtItsLimitStillChangesItsProjects() throws SQLException {
    ProjectQuotaScenario.occupy(a, owner.identityId(), 4);
    assertThat(counter(a)).isEqualTo(5);

    update.execute(command(owner, FieldChange.to("No limite"), keep(), 0));
    assertThat(counter(a)).isEqualTo(5);
    assertThat(ProjectFixture.stored(a, project)).startsWith("No limite|");
  }

  /**
   * Uma mudança cujo projeto continua travado por outra transação além do limite de espera é uma
   * falha passageira, nunca uma resposta de negócio; nada é gravado.
   */
  @Test
  void aLockWaitPastTheBoundIsTransient() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.projects where id = ? for update")) {
        lock.setObject(1, project.value());
        lock.executeQuery().close();
      }
      assertThatThrownBy(() -> update.execute(command(owner, FieldChange.to("Espera"), keep(), 0)))
          .isInstanceOf(CannotAcquireLockException.class);
      holder.rollback();
    }
    assertUnchanged();
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private UpdateProjectCommand command(
      AuthenticatedIdentity changer,
      FieldChange<String> name,
      FieldChange<String> description,
      long readVersion) {
    return command(resolver.resolve(changer, a), name, description, readVersion);
  }

  private UpdateProjectCommand command(
      TenantAccess access,
      FieldChange<String> name,
      FieldChange<String> description,
      long readVersion) {
    return new UpdateProjectCommand(access, project, name, description, version(readVersion));
  }

  private static VersionCondition version(long readVersion) {
    return VersionCondition.anyOf(Set.of(readVersion));
  }

  private static FieldChange<String> keep() {
    return FieldChange.keep();
  }

  // O projeto como foi criado, nunca revisado, e nada registrado para ele.
  private void assertUnchanged() throws SQLException {
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Original|Descricao|0|ACTIVE");
    assertThat(ProjectFixture.audited(a, project, UPDATED)).isZero();
  }

  // A vaga da criação e a participação do OWNER, mais o que o teste preparou: nada além disso.
  private void assertQuotaAndAssignmentsUntouched(int expectedAssignments) throws SQLException {
    assertThat(counter(a)).as("usage").isEqualTo(1);
    assertThat(assignments(a)).as("assignments").isEqualTo(expectedAssignments);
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

  private static void changeRole(TenantId tenant, IdentityId person, String role)
      throws SQLException {
    superuser(
        "update public.memberships set role = ? where tenant_id = ? and identity_id = ?",
        role,
        tenant.value(),
        person.value());
  }

  private static void superuser(String sql, Object... parameters) throws SQLException {
    try (Connection connection = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement = connection.prepareStatement(sql)) {
      for (int index = 0; index < parameters.length; index++) {
        statement.setObject(index + 1, parameters[index]);
      }
      assertThat(statement.executeUpdate()).as(sql).isEqualTo(1);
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
