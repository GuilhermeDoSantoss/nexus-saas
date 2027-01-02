package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipStatus;

/**
 * Os valores aceitos no parâmetro {@code status} da lista de membros. É um tipo à parte para o
 * contrato publicado não acompanhar uma renomeação do enum do domínio; qualquer outro valor é
 * {@code 400 request.invalid_parameter}.
 */
public enum MemberStatusParameter {
  ACTIVE,
  REVOKED;

  MembershipStatus toStatus() {
    return switch (this) {
      case ACTIVE -> MembershipStatus.ACTIVE;
      case REVOKED -> MembershipStatus.REVOKED;
    };
  }
}
