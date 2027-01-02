package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/** Um título de tarefa que viola a regra de {@link TaskTitle}; é respondida como {@code 400}. */
public final class InvalidTaskTitleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_title");

  /** Só {@link TaskTitle} decide isto. */
  InvalidTaskTitleException() {
    super(
        CODE,
        ErrorCategory.INVALID_INPUT,
        "The task title must have 1 to 150 characters, without control or text direction characters.");
  }
}
