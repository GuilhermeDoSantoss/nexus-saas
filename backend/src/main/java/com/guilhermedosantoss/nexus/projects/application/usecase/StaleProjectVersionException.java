package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A mudança foi feita a partir de uma versão do projeto que não é mais a gravada (FR-PRJ-05): outra
 * pessoa o mudou antes, ou a precondição enviada não nomeia a versão atual. Nada foi gravado,
 * nenhuma versão avançou e nenhum evento foi registrado. Quem chama lê o projeto de novo, recebe os
 * detalhes e o {@code ETag} atuais e decide se repete a mudança.
 *
 * <p>É respondida como {@code 412 Precondition Failed}: a precondição {@code If-Match} foi avaliada
 * como falsa (RFC 9110). O detalhe nunca diz qual foi a outra mudança.
 */
public final class StaleProjectVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.version_mismatch");

  public StaleProjectVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The project was changed since it was read; read it again before changing it.");
  }
}
