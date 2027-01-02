package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Uma descrição de tarefa que viola a regra de {@link TaskDescription}; é respondida como {@code
 * 400}.
 */
public final class InvalidTaskDescriptionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_description");

  /** Só {@link TaskDescription} decide isto. */
  InvalidTaskDescriptionException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task description must have 1 to 2000 characters, without control or text direction characters other than line breaks.");
  }
}
