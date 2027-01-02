package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um nome de projeto vindo de fora viola a regra de {@link ProjectName}.
 *
 * <p>O detalhe é constante: diz a regra e nunca repete o valor recusado, que é entrada do cliente e
 * pode trazer qualquer coisa.
 */
public final class InvalidProjectNameException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.invalid_name");

  /** Só {@link ProjectName} decide isto. */
  InvalidProjectNameException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The project name must have 1 to 150 characters, without control or text direction characters.");
  }
}
