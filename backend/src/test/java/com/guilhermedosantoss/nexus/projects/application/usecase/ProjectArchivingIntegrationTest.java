package com.guilhermedosantoss.nexus.projects.application.usecase;

import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.activeProjects;
import static com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario.counter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.GetProjectQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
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
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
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
 * Archiving projects (PRJ-04, FR-PRJ-07, UC-PRJ-06) on PostgreSQL, as the runtime role, through the
 * real resolver, matrix, quota lock and release, project lock, membership lock and audit trail.
 * Every outcome is read back as the superuser: status, archiving time, version, usage counter,
 * active projects and audit events.
 *
 * <p>Organization A is on FREE with one member of each role and one project created by its OWNER
 * through the real creation (counter 1, OWNER assigned). Other assignments are fixtures ({@link
 * ProjectFixture}), because administering participants is PRJ-05.
 */
@IntegrationTest
class ProjectArchivingIntegrationTest {

  private static final String ARCHIVED = AuditAction.PROJECT_ARCHIVED.code();

  @Autowired private ArchiveProjectUseCase archive;
  @Autowired private CreateProjectUseCase create;
  @Autowired private UpdateProjectUseCase update;
  @Autowired private GetProjectUseCase get;
  @Autowired private LockProjectQuotaUseCase lockQuota;
  @Autowired private ReleaseProjectSlotUseCase releaseSlot;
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
    a = quota.organizationOnFree("Arquivo A");
    b = quota.organizationOnFree("Arquivo B");
    owner = person(a, "owner", MembershipRole.OWNER);
    admin = person(a, "admin", MembershipRole.ADMIN);
    manager = person(a, "manager", MembershipRole.MANAGER);
    member = person(a, "member", MembershipRole.MEMBER);
    viewer = person(a, "viewer", MembershipRole.VIEWER);
    ownerOfB = person(b, "owner-b", MembershipRole.OWNER);
    project =
        create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Em uso", null)).id();
  }

  // ------------------------------------------------------------------------------ who archives

  /**
   * OWNER, ADMIN and an assigned MANAGER each archive a project: it becomes ARCHIVED with an
   * archiving time, its version moves by exactly one, the counter goes down by exactly one, one
   * {@code project.archived} event names it with the archiver as actor, and it stays readable.
   */
  @Test
  void ownerAdminAndAnAssignedManagerArchiveAndOneSlotComesBack() throws SQLException {
    ProjectId ofAdmin = ProjectFixture.counted(a, owner.identityId(), "Do ADMIN");
    ProjectId ofManager = ProjectFixture.counted(a, owner.identityId(), "Do MANAGER");
    ProjectFixture.assign(a, ofManager, manager.identityId());
    int counted = 3;
    for (Object[] archiving :
        List.of(
            new Object[] {owner, project},
            new Object[] {admin, ofAdmin},
            new Object[] {manager, ofManager})) {
      AuthenticatedIdentity archiver = (AuthenticatedIdentity) archiving[0];
      ProjectId target = (ProjectId) archiving[1];

      archive.execute(command(archiver, target, 0));
      counted--;

      assertThat(ProjectFixture.stored(a, target)).endsWith("|1|ARCHIVED");
      assertThat(
              text(
                  "select (archived_at is not null)::text from public.projects where id = ?",
                  target.value()))
          .containsExactly("true");
      assertThat(counter(a)).isEqualTo(counted).isEqualTo(activeProjects(a));
      assertThat(
              text(
                  "select actor_identity_id::text from public.audit_events"
                      + " where tenant_id = ? and action = ? and resource_id = ?",
                  a.value(),
                  ARCHIVED,
                  target.toString()))
          .containsExactly(archiver.identityId().toString());
      assertThat(get.execute(new GetProjectQuery(resolver.resolve(owner, a), target)).status())
          .isEqualTo(ProjectStatus.ARCHIVED);
    }
  }

  /**
   * An unassigned MANAGER does not see the project (404); MEMBER and VIEWER archive no project,
   * assigned or not (403); a project of another organization and an unknown one are not found.
   * Nothing moves in any case.
   */
  @Test
  void refusedArchivesChangeNothing() throws SQLException {
    assertThatThrownBy(() -> archive.execute(command(manager, project, 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    ProjectFixture.assign(a, project, member.identityId());
    ProjectFixture.assign(a, project, viewer.identityId());
    for (AuthenticatedIdentity refused : List.of(member, viewer)) {
      assertThatThrownBy(() -> archive.execute(command(refused, project, 0)))
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThatThrownBy(() -> archive.execute(command(ownerOfB, b, project, 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThatThrownBy(() -> archive.execute(command(owner, ProjectFixture.unknown(), 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertActive();
  }

  /** A suspended organization and a revoked membership are refused before any transaction. */
  @Test
  void suspendedOrganizationsAndRevokedMembersArchiveNothing() throws SQLException {
    TenantAccessScenario.revoke(a, admin.identityId());
    assertThatThrownBy(() -> resolver.resolve(admin, a))
        .isInstanceOf(TenantNotFoundException.class);
    TenantAccessScenario.suspend(a);
    assertThatThrownBy(() -> resolver.resolve(owner, a))
        .isInstanceOf(TenantSuspendedException.class);
    assertActive();
  }

  // ------------------------------------------------------------------------------ repetition

  /**
   * Archiving an archived project with its current tag changes nothing (UC-PRJ-06, A1): no slot
   * comes back a second time, no event, no new version. With the tag it had before the archiving,
   * the precondition fails ({@code 412}); without one, {@code 428}.
   */
  @Test
  void aSecondArchiveFreesNothingAgain() throws SQLException {
    archive.execute(command(owner, project, 0));
    assertThat(counter(a)).isZero();

    archive.execute(command(owner, project, 1));
    assertThatThrownBy(() -> archive.execute(command(owner, project, 0)))
        .isInstanceOf(StaleProjectVersionException.class);

    assertThat(counter(a)).isZero();
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Em uso|-|1|ARCHIVED");
    assertThat(ProjectFixture.audited(a, project, ARCHIVED)).isEqualTo(1);
  }

  /** Without If-Match, {@code 428}; with a stale version, {@code 412}; nothing moves. */
  @Test
  void theVersionGuardsTheArchive() throws SQLException {
    assertThatThrownBy(() ->
            archive.execute(
                new ArchiveProjectCommand(
                    resolver.resolve(owner, a), project, VersionCondition.absent())))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(() -> archive.execute(command(owner, project, 4)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertActive();
  }

  // ------------------------------------------------------------------------------ after it

  /**
   * An archived project is read-only (FR-PRJ-08): a change answers {@code 409}. The database
   * refuses any way back to ACTIVE, even from a privileged writer: reactivating would take a slot
   * outside the quota's transaction.
   */
  @Test
  void anArchivedProjectIsFinalAndReadOnly() throws SQLException {
    archive.execute(command(owner, project, 0));

    assertThatThrownBy(() ->
            update.execute(
                new UpdateProjectCommand(
                    resolver.resolve(owner, a),
                    project,
                    FieldChange.to("Depois"),
                    FieldChange.keep(),
                    VersionCondition.anyOf(Set.of(1L)))))
        .isInstanceOf(ProjectArchivedException.class);
    assertThatThrownBy(() ->
            superuser("update public.projects set status = 'ACTIVE' where id = ?", project.value()))
        .isInstanceOf(SQLException.class)
        .hasMessageContaining("cannot be reactivated");
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Em uso|-|1|ARCHIVED");
  }

  // ------------------------------------------------------------------------------ atomicity

  /**
   * The audit trail fails after the status and the counter were written: everything rolls back. The
   * project is active at version 0 and the slot is still taken; the archive then succeeds.
   */
  @Test
  void aFailingAuditUndoesTheArchiveAndTheRelease() throws SQLException {
    ArchiveProjectUseCase failing =
        new DefaultArchiveProjectUseCase(
            guard,
            transactions,
            lockQuota,
            releaseSlot,
            revisions,
            membershipRole,
            record -> {
              audit.execute(record);
              throw new IllegalStateException("audit store unavailable");
            });

    assertThatThrownBy(() -> failing.execute(command(owner, project, 0)))
        .isInstanceOf(IllegalStateException.class);
    assertActive();

    archive.execute(command(owner, project, 0));
    assertThat(counter(a)).isZero();
  }

  /** The release fails after the counter went down: the status is rolled back with it. */
  @Test
  void aFailingReleaseUndoesTheArchive() throws SQLException {
    ArchiveProjectUseCase failing =
        new DefaultArchiveProjectUseCase(
            guard,
            transactions,
            lockQuota,
            context -> {
              releaseSlot.execute(context);
              throw new IllegalStateException("counter failure injected after the release");
            },
            revisions,
            membershipRole,
            audit);

    assertThatThrownBy(() -> failing.execute(command(owner, project, 0)))
        .isInstanceOf(IllegalStateException.class);
    assertActive();
  }

  /**
   * A counter that would go below zero is a consistency defect, never a silent success: a project
   * active in the table but not counted cannot be archived, and nothing is written.
   */
  @Test
  void theCounterNeverGoesBelowZero() throws SQLException {
    archive.execute(command(owner, project, 0));
    ProjectId uncounted =
        ProjectFixture.project(a, owner.identityId(), "Fora da conta", Instant.now());

    assertThatThrownBy(() -> archive.execute(command(owner, uncounted, 0)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(counter(a)).isZero();
    assertThat(ProjectFixture.stored(a, uncounted)).isEqualTo("Fora da conta|-|0|ACTIVE");
  }

  /**
   * The store's own guarantees, apart from the locks the use case takes: an archive from a version
   * no longer stored writes nothing, and neither does an archive of a project already archived.
   */
  @Test
  void theStoreArchivesOnlyAnActiveProjectFromItsVersion() throws SQLException {
    TenantAccess access = resolver.resolve(owner, a);
    Project toArchive =
        Project.stored(
                a,
                project,
                ProjectName.of("Em uso"),
                Optional.empty(),
                ProjectStatus.ACTIVE,
                owner.identityId())
            .archive()
            .orElseThrow();

    assertThat(transactions.execute(access.context(), () -> revisions.archive(toArchive, 3)))
        .isEmpty();
    assertActive();
    assertThat(transactions.execute(access.context(), () -> revisions.archive(toArchive, 0)))
        .hasValueSatisfying(revision -> assertThat(revision.version()).isEqualTo(1));
    assertThat(transactions.execute(access.context(), () -> revisions.archive(toArchive, 1)))
        .as("an archived project is not archived again")
        .isEmpty();
    assertThat(ProjectFixture.version(a, project)).isEqualTo(1);
  }

  // ------------------------------------------------------------------------------ re-checks

  /**
   * The role is read again, locked, in the transaction: an ADMIN revoked after its request was
   * resolved gets {@code 404 tenant.not_found}; one demoted to MEMBER (and assigned) gets {@code
   * 403}. Nothing moves.
   */
  @Test
  void aRoleLostAfterResolutionIsCaughtInTheTransaction() throws SQLException {
    TenantAccess revoked = resolver.resolve(admin, a);
    TenantAccessScenario.revoke(a, admin.identityId());
    assertThatThrownBy(() -> archive.execute(command(revoked, project, 0)))
        .isInstanceOf(TenantNotFoundException.class);

    TenantAccess demoted = resolver.resolve(owner, a);
    changeRole(a, owner.identityId(), "MEMBER");
    assertThatThrownBy(() -> archive.execute(command(demoted, project, 0)))
        .isInstanceOf(PermissionDeniedException.class);
    assertActive();
  }

  /** The counter held by another transaction past the bound: transient, nothing written. */
  @Test
  void aLockWaitPastTheBoundIsTransient() throws Exception {
    try (Connection holder = PostgresTestDatabase.shared().connectAsSuperuser()) {
      holder.setAutoCommit(false);
      try (PreparedStatement lock =
          holder.prepareStatement("select 1 from public.usage where tenant_id = ? for update")) {
        lock.setObject(1, a.value());
        lock.executeQuery().close();
      }
      assertThatThrownBy(() -> archive.execute(command(owner, project, 0)))
          .isInstanceOf(CannotAcquireLockException.class);
      holder.rollback();
    }
    assertActive();
  }

  // ------------------------------------------------------------------------------ the journey

  /**
   * The business flow: FREE with five active projects refuses a sixth; archiving one brings the
   * counter to four; the next creation succeeds and the counter is five again. The archived project
   * keeps its history: readable, ARCHIVED, with its creation and archiving events.
   */
  @Test
  void archivingFreesTheSlotThatTheNextCreationTakes() throws SQLException {
    for (int index = 2; index <= 5; index++) {
      create.execute(
          new CreateProjectCommand(resolver.resolve(owner, a), "Projeto " + index, null));
    }
    assertThat(counter(a)).isEqualTo(5);
    assertThatThrownBy(() ->
            create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Sexto", null)))
        .isInstanceOf(ProjectQuotaExceededException.class);

    archive.execute(command(owner, project, 0));
    assertThat(counter(a)).isEqualTo(4).isEqualTo(activeProjects(a));

    create.execute(new CreateProjectCommand(resolver.resolve(owner, a), "Sexto", null));
    assertThat(counter(a)).isEqualTo(5).isEqualTo(activeProjects(a));
    assertThat(get.execute(new GetProjectQuery(resolver.resolve(owner, a), project)).status())
        .isEqualTo(ProjectStatus.ARCHIVED);
    assertThat(
            text(
                "select string_agg(action, ' ' order by occurred_at, id) from public.audit_events"
                    + " where tenant_id = ? and resource_id = ?",
                a.value(),
                project.toString()))
        .containsExactly("project.created project.archived");
  }

  // ------------------------------------------------------------------------------ helpers

  private ArchiveProjectCommand command(
      AuthenticatedIdentity archiver, ProjectId target, long readVersion) {
    return command(archiver, a, target, readVersion);
  }

  private ArchiveProjectCommand command(
      AuthenticatedIdentity archiver, TenantId tenant, ProjectId target, long readVersion) {
    return command(resolver.resolve(archiver, tenant), target, readVersion);
  }

  private static ArchiveProjectCommand command(
      TenantAccess access, ProjectId target, long readVersion) {
    return new ArchiveProjectCommand(access, target, VersionCondition.anyOf(Set.of(readVersion)));
  }

  // The project as created, still active and counted, with no archiving recorded.
  private void assertActive() throws SQLException {
    assertThat(ProjectFixture.stored(a, project)).isEqualTo("Em uso|-|0|ACTIVE");
    assertThat(counter(a)).isEqualTo(1);
    assertThat(ProjectFixture.audited(a, project, ARCHIVED)).isZero();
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
