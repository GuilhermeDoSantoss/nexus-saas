package com.guilhermedosantoss.nexus.access.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * O guarda de permissões responde a partir do papel que o acesso resolvido leva, e só dele ({@code
 * ACC-01}). Toda célula da própria matriz é fixada por {@code RolePermissionMatrixTest}.
 */
class DefaultPermissionGuardTest {

  private static final IdentityId PERSON = new IdentityId(UUID.randomUUID());
  private static final TenantId ORGANIZATION_A = new TenantId(UUID.randomUUID());
  private static final TenantId ORGANIZATION_B = new TenantId(UUID.randomUUID());

  private final DefaultPermissionGuard guard =
      new DefaultPermissionGuard(RolePermissionMatrix.standard());

  /** A mesma pessoa, OWNER em A e MEMBER em B: cada acesso responde com o próprio papel. */
  @Test
  void eachAccessIsDecidedWithTheRoleOfItsOwnOrganization() {
    TenantAccess ownerOfA = access(ORGANIZATION_A, TenantRole.OWNER);
    TenantAccess memberOfB = access(ORGANIZATION_B, TenantRole.MEMBER);

    assertThat(guard.decide(ownerOfA, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()))
        .isEqualTo(AuthorizationDecision.ALLOWED);
    assertThat(guard.decide(memberOfB, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
    assertThat(guard.decide(ownerOfA, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()))
        .as("back to A: nothing of B carried over")
        .isEqualTo(AuthorizationDecision.ALLOWED);
  }

  @Test
  void requireLetsAnAllowedActionProceed() {
    assertThatCode(() ->
            guard.require(
                access(ORGANIZATION_A, TenantRole.ADMIN),
                Permission.AUDIT_READ,
                ResourceFacts.none()))
        .doesNotThrowAnyException();
  }

  /** Os dois tipos de negação param a operação com o mesmo problema constante. */
  @Test
  void requireStopsEveryDenialWithTheSameConstantProblem() {
    TenantAccess viewer = access(ORGANIZATION_A, TenantRole.VIEWER);
    TenantAccess manager = access(ORGANIZATION_A, TenantRole.MANAGER);

    for (Runnable denied :
        new Runnable[] {
          () -> guard.require(viewer, Permission.PROJECT_UPDATE, ResourceFacts.project(true)),
          () -> guard.require(manager, Permission.PROJECT_UPDATE, ResourceFacts.project(false))
        }) {
      assertThatThrownBy(denied::run)
          .isInstanceOfSatisfying(
              PermissionDeniedException.class,
              refused -> {
                assertThat(refused.code().value()).isEqualTo("authorization.permission_denied");
                assertThat(refused.category()).isEqualTo(ErrorCategory.ACCESS_DENIED);
                assertThat(refused.detail())
                    .doesNotContain("VIEWER", "MANAGER", "PROJECT", ORGANIZATION_A.toString());
              });
    }
  }

  @Test
  void aQuestionWithoutAccessIsRejected() {
    assertThatNullPointerException()
        .isThrownBy(() -> guard.decide(null, Permission.TASK_READ, ResourceFacts.none()));
    assertThatNullPointerException().isThrownBy(() -> new DefaultPermissionGuard(null));
  }

  private static TenantAccess access(TenantId tenant, TenantRole role) {
    return new TenantAccess(new TenantContext(tenant, PERSON), role);
  }
}
