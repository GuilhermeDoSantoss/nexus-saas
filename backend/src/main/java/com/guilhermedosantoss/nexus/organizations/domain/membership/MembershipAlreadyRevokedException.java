package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Foi pedida a revogação de uma membership que já está revogada. É um conflito, e não um sucesso
 * silencioso, para um comando duplicado ficar visível. O detalhe nunca nomeia a pessoa nem a
 * organização.
 */
public final class MembershipAlreadyRevokedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_already_revoked");

  /** Só {@link Membership} decide isto. */
  MembershipAlreadyRevokedException() {
    super(CODE, ErrorCategory.CONFLICT, "The membership is already revoked.");
  }
}
