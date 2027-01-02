package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A mudança foi feita a partir de uma versão da tarefa que não é mais a gravada (TSK-03): ela mudou
 * antes (outra atualização, ou a retirada do responsável por uma mudança de papel ou uma saída), ou
 * a precondição não nomeia a versão atual. Nada foi gravado. É respondida como {@code 412}; o
 * detalhe nunca diz qual foi a outra mudança.
 */
public final class StaleTaskVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("task.version_mismatch");

  public StaleTaskVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The task was changed since it was read; read it again before changing it.");
  }
}
