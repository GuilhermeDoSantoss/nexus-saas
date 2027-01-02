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
 * A guarda de permissões ({@code ACC-01}): o papel de um acesso resolvido, conferido na matriz de
 * permissões.
 *
 * <p>O papel só vem do {@link TenantAccess}, que só o resolvedor de acesso à organização pode
 * produzir para esta requisição, a partir da membership gravada. O papel de outra organização não
 * pode ser usado: cada acesso leva o papel da própria, e a transação de tenant recusa trabalho em
 * qualquer outra. Sem acesso ao banco, sem cache e sem estado entre chamadas.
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
