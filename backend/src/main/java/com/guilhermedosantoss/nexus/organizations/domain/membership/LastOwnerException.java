package com.guilhermedosantoss.nexus.organizations.domain.membership;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Remover ou rebaixar este membro deixaria a organização sem um OWNER ativo ({@code ACC-02}). É um
 * conflito com o estado atual: depois que outro membro vira OWNER, a mesma requisição dá certo. O
 * detalhe não nomeia a pessoa nem a organização.
 */
public final class LastOwnerException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.last_owner");

  /** Só {@link OwnerContinuity} decide isto. */
  LastOwnerException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization must keep at least one active owner; make another member owner first.");
  }
}
