package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.FieldChange;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.UpdateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRevisions;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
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
 * Mudanças de projeto com a matriz de permissões real e substitutos que registram no lugar do
 * armazenamento, do lock da membership e da trilha de auditoria: a ordem dos passos, o que é
 * recusado antes de qualquer transação, o que responde como não encontrado e quando nada é gravado.
 * O comportamento do banco está provado no PostgreSQL em {@code ProjectUpdateIntegrationTest}.
 */
class DefaultUpdateProjectUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final ProjectId PROJECT = ProjectId.generate();
  private static final Instant CREATED_AT = Instant.parse("2026-12-24T10:00:00Z");
  private static final Instant REVISED_AT = Instant.parse("2026-12-25T10:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> roleAtCommit = Optional.of(TenantRole.OWNER);
  private boolean assigned = true;
  private ProjectStatus status = ProjectStatus.ACTIVE;
  private Project revisedProject;

  private final UpdateProjectUseCase update =
      new DefaultUpdateProjectUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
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
  void anAllowedRoleChangesTheProjectInOrder(TenantRole role) {
    roleAtCommit = Optional.of(role);

    ProjectDetails changed = update.execute(command(role, FieldChange.to("  Novo  "), keep(), 3));

    assertThat(events)
        .containsExactly(
            "begin",
            "lock project",
            "lock membership",
            "revise from 3",
            "audit project.updated " + PROJECT,
            "commit");
    assertThat(changed.name()).isEqualTo("Novo");
    assertThat(changed.description()).contains("Antiga");
    assertThat(changed.version()).isEqualTo(4);
    assertThat(changed.updatedAt()).isEqualTo(REVISED_AT);
    assertThat(revisedProject.createdBy()).as("the creator never changes").isEqualTo(CALLER);
  }

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void aRoleThatChangesNoProjectIsRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> update.execute(command(role, FieldChange.to("X"), keep(), 0)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void anUnassignedManagerSeesNoProjectAndChangesNothing() {
    roleAtCommit = Optional.of(TenantRole.MANAGER);
    assigned = false;

    assertThatThrownBy(
            () -> update.execute(command(TenantRole.MANAGER, FieldChange.to("X"), keep(), 0)))
        .isInstanceOf(ProjectNotFoundException.class);
    assertThat(events).containsExactly("begin", "lock project", "lock membership", "rolled back");
  }

  @Test
  void aRoleLostBeforeTheLockIsRefusedInsideTheTransaction() {
    roleAtCommit = Optional.of(TenantRole.MEMBER);

    assertThatThrownBy(
            () -> update.execute(command(TenantRole.ADMIN, FieldChange.to("X"), keep(), 0)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).doesNotContain("revise from 0");
  }

  @Test
  void thePreconditionIsEvaluatedAfterTheAuthorization() {
    roleAtCommit = Optional.of(TenantRole.MEMBER);
    UpdateProjectCommand withoutPrecondition =
        new UpdateProjectCommand(
            access(TenantRole.ADMIN),
            PROJECT,
            FieldChange.to("X"),
            keep(),
            VersionCondition.absent());

    assertThatThrownBy(() -> update.execute(withoutPrecondition))
        .isInstanceOf(PermissionDeniedException.class);

    roleAtCommit = Optional.of(TenantRole.ADMIN);
    assertThatThrownBy(() -> update.execute(withoutPrecondition))
        .isInstanceOf(PreconditionRequiredException.class);
    assertThatThrownBy(
            () -> update.execute(command(TenantRole.ADMIN, FieldChange.to("X"), keep(), 2)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertThat(events).doesNotContain("revise from 3", "revise from 2");
  }

  @Test
  void anEditThatChangesNothingWritesAndAuditsNothing() {
    ProjectDetails same =
        update.execute(
            command(TenantRole.OWNER, FieldChange.to("Atual"), FieldChange.to(" Antiga "), 3));

    assertThat(same.version()).isEqualTo(3);
    assertThat(same.updatedAt()).isEqualTo(CREATED_AT);
    assertThat(events).containsExactly("begin", "lock project", "lock membership", "commit");
  }

  @Test
  void aDescriptionSentAsNullIsRemovedAndOmittedFieldsAreKept() {
    ProjectDetails changed =
        update.execute(command(TenantRole.OWNER, keep(), FieldChange.to(null), 3));

    assertThat(changed.name()).isEqualTo("Atual");
    assertThat(changed.description()).isEmpty();
    assertThat(revisedProject.description()).isEmpty();
  }

  @Test
  void aVersionThatMovedBetweenTheReadAndTheUpdateIsStale() {
    RecordingRevisions racing =
        new RecordingRevisions() {
          @Override
          public Optional<Revision> revise(Project revised, long readVersion) {
            events.add("revise from " + readVersion);
            return Optional.empty();
          }
        };
    UpdateProjectUseCase update =
        new DefaultUpdateProjectUseCase(
            new DefaultPermissionGuard(RolePermissionMatrix.standard()),
            new RecordingRunner(),
            racing,
            (LockMembershipRoleUseCase) context -> roleAtCommit,
            (RecordAuditEventUseCase) record -> events.add("audit"));

    assertThatThrownBy(
            () -> update.execute(command(TenantRole.OWNER, FieldChange.to("Outro"), keep(), 3)))
        .isInstanceOf(StaleProjectVersionException.class);
    assertThat(events).doesNotContain("audit").endsWith("rolled back");
  }

  private static FieldChange<String> keep() {
    return FieldChange.keep();
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }

  private static UpdateProjectCommand command(
      TenantRole role, FieldChange<String> name, FieldChange<String> description, long version) {
    return new UpdateProjectCommand(
        access(role), PROJECT, name, description, VersionCondition.anyOf(Set.of(version)));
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
      throw new AssertionError("A change never runs a read-only transaction");
    }
  }

  private class RecordingRevisions implements ProjectRevisions {

    @Override
    public Optional<LockedProject> lockForChange(
        TenantId tenantId, ProjectId projectId, IdentityId changer) {
      assertThat(changer).isEqualTo(CALLER);
      events.add("lock project");
      Project stored =
          Project.stored(
              tenantId,
              projectId,
              ProjectName.of("Atual"),
              ProjectDescription.of("Antiga"),
              status,
              CALLER);
      return Optional.of(new LockedProject(stored, 3, CREATED_AT, CREATED_AT, assigned));
    }

    @Override
    public Optional<LockedProject> lockAgainstArchive(
        TenantId tenantId, ProjectId projectId, IdentityId writer) {
      throw new AssertionError("A change of name or description never locks the project for share");
    }

    @Override
    public Optional<Revision> revise(Project revised, long readVersion) {
      events.add("revise from " + readVersion);
      revisedProject = revised;
      return Optional.of(new Revision(readVersion + 1, REVISED_AT));
    }

    @Override
    public Optional<Revision> archive(Project archived, long readVersion) {
      throw new AssertionError("A change of name or description never archives");
    }
  }
}
