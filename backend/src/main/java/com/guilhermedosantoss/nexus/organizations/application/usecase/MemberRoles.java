package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;

/**
 * Converte o papel gravado na membership no papel do contrato de autorização, explicitamente.
 *
 * <p>Os dois tipos existem de propósito (ver {@code TenantRole}); um switch com todas as
 * constantes, e sem {@code valueOf}, faz de um papel novo um erro de compilação aqui, em vez de uma
 * diferença silenciosa. Um teste de paridade falha se os dois conjuntos um dia divergirem.
 */
final class MemberRoles {

  private MemberRoles() {}

  static TenantRole toTenantRole(MembershipRole role) {
    return switch (role) {
      case OWNER -> TenantRole.OWNER;
      case ADMIN -> TenantRole.ADMIN;
      case MANAGER -> TenantRole.MANAGER;
      case MEMBER -> TenantRole.MEMBER;
      case VIEWER -> TenantRole.VIEWER;
    };
  }
}
