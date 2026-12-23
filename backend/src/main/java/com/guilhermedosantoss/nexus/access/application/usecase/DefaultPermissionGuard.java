package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;

/**
 * The permission guard ({@code ACC-01}): the role of a resolved tenant access, checked against the
 * permission matrix.
 *
 * <p>The role comes only from the {@link TenantAccess}, which only the tenant access resolver can
 * produce for this request from the stored membership. A role of another organization cannot be
 * used: each access carries the role of its own tenant, and the tenant transaction refuses work on
 * any other tenant. No database access, no cache, no state between calls.
 */
public final class DefaultPermissionGuard implements PermissionGuard {

  private final RolePermissionMatrix matrix;

  public DefaultPermissionGuard(RolePermissionMatrix matrix) {
    this.matrix = Objects.requireNonNull(matrix, "matrix");
  }

  @Override
  public AuthorizationDecision decide(
      TenantAccess access, Permission permission, ResourceFacts facts) {
    Objects.requireNonNull(access, "access");
    return matrix.decide(access.role(), permission, facts);
  }

  @Override
  public AuthorizationDecision decideForRole(
      TenantRole role, Permission permission, ResourceFacts facts) {
    return matrix.decide(role, permission, facts);
  }
}
