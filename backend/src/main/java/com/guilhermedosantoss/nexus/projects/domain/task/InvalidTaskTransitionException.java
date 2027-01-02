package com.guilhermedosantoss.nexus.projects.domain.task;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Uma mudança de situação que a máquina de estados não permite ({@link TaskStatus}, {@code
 * GOV-05}), seja qual for o papel de quem chama: por exemplo, {@code TODO → DONE}, ou qualquer
 * mudança a partir de {@code CANCELED}. É respondida como {@code 409 Conflict}: a requisição está
 * bem formada e pode ser permitida a quem chama, mas a situação atual da tarefa não a aceita. Nada
 * muda.
 */
public final class InvalidTaskTransitionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.invalid_transition");

  /** Só {@link Task} decide isto. */
  InvalidTaskTransitionException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The task cannot move from its current status to the one requested.");
  }
}
