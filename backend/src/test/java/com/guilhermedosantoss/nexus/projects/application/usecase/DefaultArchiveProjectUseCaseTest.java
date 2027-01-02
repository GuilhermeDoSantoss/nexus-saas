package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.ArchiveProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectName;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PreconditionRequiredException;
import com.guilhermedosantoss.nexus.shared.application.usecase.VersionCondition;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * O arquivamento com a matriz de permissões real e substitutos que registram no lugar da quota, do
 * armazenamento, do lock da membership e da trilha de auditoria: a ordem de locks da ADR-006
 * (contador, projeto, membership), o que é recusado antes de qualquer transação, a precondição
 * depois da autorização, a operação sem efeito num projeto arquivado, e que uma vaga só é liberada
 * depois de a situação ser gravada. O comportamento do banco está provado no PostgreSQL em {@code
 * ProjectArchivingIntegrationTest}.
 */
class DefaultArchiveProjectUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final Instant AT = Instant.parse("2026-12-25T10:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> roleAtCommit = Optional.of(TenantRole.OWNER);
  private boolean assigned = true;
  private ProjectStatus status = ProjectStatus.ACTIVE;
  private boolean versionStillStored = true;

  private final ArchiveProjectUseCase archive =
      new DefaultArchiveProjectUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          (LockProjectQuotaUseCase) context -> events.add("lock usage"),
          (ReleaseProjectSlotUseCase) context -> events.add("release slot"),
          new RecordingRevisions(),
          (LockMembershipRoleUseCase)
              context -> {
                events.add("lock membership");
                return roleAtCommit;
              },
          (RecordAuditEventUseCase)
              record -> events.add("audit " + record.action().code() + " " + record.resourceId()));

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN", "MANAGER"})
  void anAllowedRoleArchivesInTheLockOrderAndReleasesOneSlot(TenantRole role) {
    roleAtCommit = Optional.of(role);

    archive.execute(command(role, 3));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock usage",
            "lock project",
            "lock membership",
            "archive from 3",
            "release slot",
            "audit project.archived " + PROJECT,
            "commit");
  }

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void aRoleThatArchivesNoProjectIsRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> archive.execute(command(role, 3)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void anUnassignedManagerSeesNoProjectAndNothingIsReleased() {
    roleAtCommit = Optional.of(TenantRole.MANAGER);
    assigned = false;

    assertThatThrownBy(() -> archive.execute(command(TenantRole.MANAGER, 3)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(events).doesNotContain("release slot").endsWith("rolled back");
  }

  @Test
  void thePreconditionIsEvaluatedAfterTheAuthorization() {
    roleAtCommit = Optional.of(TenantRole.VIEWER);
    ArchiveProjectCommand withoutPrecondition =
        new ArchiveProjectCommand(access(TenantRole.ADMIN), PROJECT, VersionCondition.absent());
    assertThatThrownBy(() -> archive.execute(withoutPrecondition))
        .isInstanceOf(PermissionDeniedException.class);

    roleAtCommit = Optional.of(TenantRole.ADMIN);
    assertThatThrownBy(() -> archive.execute(withoutPrecondition))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(() -> archive.execute(command(TenantRole.ADMIN, 2)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertThat(events).doesNotContain("release slot");
  }

  @Test
  void anArchivedProjectIsLeftAsItIsAndFreesNoSecondSlot() {
    status = ProjectStatus.ARCHIVED;

    archive.execute(command(TenantRole.OWNER, 3));

    assertThat(events)
        .containsExactly("begin", "lock usage", "lock project", "lock membership", "commit");
  }

  @Test
  void aVersionThatMovedBeforeTheWriteReleasesNothing() {
    versionStillStored = false;

    assertThatThrownBy(() -> archive.execute(command(TenantRole.OWNER, 3)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertThat(events).doesNotContain("release slot").endsWith("rolled back");
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }

  private static ArchiveProjectCommand command(TenantRole role, long version) {
    return new ArchiveProjectCommand(
        access(role), PROJECT, VersionCondition.anyOf(Set.of(version)));
  }

  private final class RecordingRunner implements TenantTransactionRunner {

    @Override
    public <T> T execute(TenantContext context, Supplier<T> work) {
      assertThat(context.tenantId()).isEqualTo(TENANT);
      events.add("begin");
      try {
        T result = work.get();
        events.add("commit");
        return result;
      } catch (RuntimeException failure) {
        events.add("rolled back");
        throw failure;
      }
    }

    @Override
    public <T> T read(TenantContext context, Supplier<T> work) {
      throw new AssertionError("Archiving never runs a read-only transaction");
    }
  }

  private final class RecordingRevisions implements ProjectRevisions {

    @Override
    public Optional<LockedProject> lockForChange(
        TenantId tenantId, ProjectId projectId, IdentityId changer) {
      events.add("lock project");
      Project stored =
          Project.stored(
              tenantId, projectId, ProjectName.of("Alvo"), Optional.empty(), status, CALLER);
      return Optional.of(new LockedProject(stored, 3, AT, AT, assigned));
    }

    @Override
    public Optional<LockedProject> lockAgainstArchive(
        TenantId tenantId, ProjectId projectId, IdentityId writer) {
      throw new AssertionError("Archiving never locks the project for share");
    }

    @Override
    public Optional<Revision> revise(Project revised, long readVersion) {
      throw new AssertionError("Archiving never revises name or description");
    }

    @Override
    public Optional<Revision> archive(Project archived, long readVersion) {
      assertThat(archived.status()).isEqualTo(ProjectStatus.ARCHIVED);
      events.add("archive from " + readVersion);
      return versionStillStored ? Optional.of(new Revision(readVersion + 1, AT)) : Optional.empty();
    }
  }
}
