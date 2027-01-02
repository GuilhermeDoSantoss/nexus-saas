package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Uma descrição de projeto vinda de fora viola a regra de {@link ProjectDescription}.
 *
 * <p>O detalhe é constante: diz a regra e nunca repete o valor recusado, que é entrada do cliente e
 * pode trazer qualquer coisa.
 */
public final class InvalidProjectDescriptionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.invalid_description");

  /** Só {@link ProjectDescription} decide isto. */
  InvalidProjectDescriptionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The project description must have at most 2000 characters, without control or text direction characters other than line breaks.");
  }
}
