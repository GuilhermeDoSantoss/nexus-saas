package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A identidade já tem uma membership nesta organização (ativa ou revogada).
 *
 * <p>Faz parte do contrato de {@link MembershipRepository}: só o banco sabe disso, pela chave
 * primária {@code (tenant_id, identity_id)}. Uma membership revogada também conta: a única volta
 * aprovada é aceitar um novo convite, que reativa a mesma linha ({@code ACC-04}) em vez de
 * acrescentar outra, e criar em silêncio um segundo vínculo apagaria o histórico do primeiro. O
 * detalhe nunca nomeia a pessoa nem a organização.
 */
public final class MembershipAlreadyExistsException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_already_exists");

  public MembershipAlreadyExistsException(Throwable cause) {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "This person already has a membership in the organization.",
        cause);
  }
}
