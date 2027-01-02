package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Foi pedida uma mudança a um projeto arquivado, que é só de leitura (FR-PRJ-08): ele continua
 * podendo ser lido, mantém o histórico e libera a vaga dele na quota, mas os detalhes não mudam
 * mais.
 *
 * <p>É respondida como {@code 409 Conflict}: a requisição está bem formada e é permitida a quem
 * chama, mas o estado do projeto não a aceita.
 */
public final class ProjectArchivedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.archived");

  /** Só {@link Project} decide isto. */
  ProjectArchivedException() {
    super(CODE, ErrorCategory.CONFLICT, "The project is archived and can no longer be changed.");
  }
}
