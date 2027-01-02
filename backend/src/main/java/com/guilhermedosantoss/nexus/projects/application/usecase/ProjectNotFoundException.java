package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Nenhum projeto que quem chama pode ler tem este identificador na organização da rota (FR-PRJ-04).
 *
 * <p>É uma resposta só para três situações, de propósito: o projeto não existe, é de outra
 * organização (o Row-Level Security o esconde), ou existe e quem chama não pode vê-lo (MANAGER,
 * MEMBER ou VIEWER que não participa dele). Distingui-las confirmaria que um projeto existe a quem
 * não deve saber (ADR-005). É respondida como {@code 404}; o detalhe é constante.
 */
public final class ProjectNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.not_found");

  public ProjectNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The project was not found.");
  }
}
