package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.domain.project.InvalidProjectDescriptionException;
import com.guilhermedosantoss.nexus.projects.domain.project.InvalidProjectNameException;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A criação de projetos com a matriz de permissões real e substitutos que registram no lugar dos
 * outros módulos e do armazenamento: a ordem dos passos, o que é recusado antes de qualquer
 * transação e o que uma falha dentro dela deixa para trás. O próprio comportamento do banco está
 * provado no PostgreSQL em {@code ProjectCreationIntegrationTest}.
 */
class DefaultCreateProjectUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final Instant CREATED_AT = Instant.parse("2026-12-24T10:00:00Z");

  private final List<String> events = new ArrayList<>();
  private Optional<TenantRole> roleAtCommit = Optional.of(TenantRole.OWNER);
  private RuntimeException quotaFailure;
  private RuntimeException auditFailure;
  private Project inserted;

  private final CreateProjectUseCase create =
      new DefaultCreateProjectUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new RecordingRunner(),
          (ReserveProjectSlotUseCase)
              context -> {
                events.add("reserve slot");
                if (quotaFailure != null) {
                  throw quotaFailure;
                }
              },
          (LockMembershipRoleUseCase)
              context -> {
                events.add("lock membership");
                return roleAtCommit;
              },
          new RecordingProjects(),
          (RecordAuditEventUseCase)
              record -> {
                events.add("audit " + record.action().code() + " " + record.resourceType());
                if (auditFailure != null) {
                  throw auditFailure;
                }
              });

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN", "MANAGER"})
  void aRoleWithThePermissionCreatesInOrderInOneTransaction(TenantRole role) {
    roleAtCommit = Optional.of(role);

    CreatedProject created = create.execute(command(role, "  Site   novo ", " Escopo "));

    assertThat(events)
        .containsExactly(
            "begin",
            "reserve slot",
            "lock membership",
            "insert project",
            "assign creator",
            "audit project.created project",
            "commit");
    assertThat(created.name()).isEqualTo("Site novo");
    assertThat(created.description()).contains("Escopo");
    assertThat(created.status()).isEqualTo(ProjectStatus.ACTIVE);
    assertThat(created.version()).isZero();
    assertThat(created.createdAt()).isEqualTo(CREATED_AT);
    // A organização e o autor são os do contexto, nunca os do comando.
    assertThat(inserted.tenantId()).isEqualTo(TENANT);
    assertThat(inserted.createdBy()).isEqualTo(CALLER);
    assertThat(created.id()).isEqualTo(inserted.id());
  }

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MEMBER", "VIEWER"})
  void aRoleWithoutThePermissionIsRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> create.execute(command(role, "Site", null)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void invalidInputIsRefusedBeforeAnyTransaction() {
    assertThatThrownBy(() -> create.execute(command(TenantRole.OWNER, "   ", null)))
        .isInstanceOf(InvalidProjectNameException.class);
    assertThatThrownBy(() -> create.execute(command(TenantRole.OWNER, "Site", "x".repeat(2001))))
        .isInstanceOf(InvalidProjectDescriptionException.class);
    assertThat(events).isEmpty();
  }

  @Test
  void aQuotaRefusalStopsBeforeTheProjectAndRollsBack() {
    quotaFailure = new Refusal("entitlements.quota_exceeded");

    assertThatThrownBy(() -> create.execute(command(TenantRole.OWNER, "Site", null)))
        .isSameAs(quotaFailure);
    assertThat(events).containsExactly("begin", "reserve slot", "rolled back");
  }

  /** A membership foi revogada depois de a requisição ser resolvida: nada é criado. */
  @Test
  void aMembershipRevokedDuringTheRequestCreatesNothing() {
    roleAtCommit = Optional.empty();

    assertThatThrownBy(() -> create.execute(command(TenantRole.OWNER, "Site", null)))
        .isInstanceOf(TenantNotFoundException.class);
    assertThat(events).containsExactly("begin", "reserve slot", "lock membership", "rolled back");
  }

  /**
   * Um MANAGER rebaixado para MEMBER depois de a requisição ser resolvida: decide o papel que ele
   * tem agora.
   */
  @Test
  void aRoleLostDuringTheRequestCreatesNothing() {
    roleAtCommit = Optional.of(TenantRole.MEMBER);

    assertThatThrownBy(() -> create.execute(command(TenantRole.MANAGER, "Site", null)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).containsExactly("begin", "reserve slot", "lock membership", "rolled back");
  }

  @Test
  void aFailingAuditRollsEverythingBack() {
    auditFailure = new IllegalStateException("audit failure injected");

    assertThatThrownBy(() -> create.execute(command(TenantRole.OWNER, "Site", null)))
        .isSameAs(auditFailure);
    assertThat(events).last().isEqualTo("rolled back");
    assertThat(events).doesNotContain("commit");
  }

  private static CreateProjectCommand command(TenantRole role, String name, String description) {
    return new CreateProjectCommand(
        new TenantAccess(new TenantContext(TENANT, CALLER), role), name, description);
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
      throw new AssertionError("Creation never runs a read-only transaction");
    }
  }

  private final class RecordingProjects implements ProjectRepository {

    @Override
    public Stored add(Project project) {
      events.add("insert project");
      inserted = project;
      return new Stored(ProjectStatus.ACTIVE, 0, CREATED_AT);
    }

    @Override
    public void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member) {
      assertThat(tenantId).isEqualTo(TENANT);
      assertThat(projectId).isEqualTo(inserted.id());
      assertThat(member).isEqualTo(CALLER);
      events.add("assign creator");
    }
  }

  /** Uma recusa de negócio levantada pela quota, como é a de verdade. */
  private static final class Refusal extends NexusException {
    private static final long serialVersionUID = 1L;

    Refusal(String code) {
      super(ErrorCode.of(code), ErrorCategory.CONFLICT, "refused");
    }
  }
}
