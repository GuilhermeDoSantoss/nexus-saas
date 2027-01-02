package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O papel pedido não é um dos cinco papéis ({@code ACC-02}). O detalhe lista os nomes aceitos, que
 * são públicos, e nunca repete o valor recusado.
 */
public final class InvalidMembershipRoleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_member_role");

  /** Só {@link MembershipRole} decide isto. */
  InvalidMembershipRoleException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The role must be one of OWNER, ADMIN, MANAGER, MEMBER or VIEWER.");
  }
}
