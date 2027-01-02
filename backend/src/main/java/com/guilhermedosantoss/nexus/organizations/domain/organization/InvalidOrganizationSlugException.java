package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um slug de organização vindo de fora não segue o formato dos slugs.
 *
 * <p>O detalhe é constante: diz a regra e nunca repete o valor recusado, que é entrada do cliente e
 * pode trazer qualquer coisa.
 */
public final class InvalidOrganizationSlugException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.invalid_slug");

  /** Só {@link OrganizationSlug} decide isto. */
  InvalidOrganizationSlugException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The organization slug must have 3 to 63 lowercase letters, digits or single hyphens, starting and ending with a letter or digit.");
  }
}
