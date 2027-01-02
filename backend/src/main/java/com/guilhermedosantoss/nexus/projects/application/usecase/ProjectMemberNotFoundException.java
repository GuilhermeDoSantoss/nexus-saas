package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A identidade indicada para participar de um projeto não é um membro ativo da organização
 * (FR-PRJ-06, invariante I7): desconhecida, revogada, ou membro só de outra organização. É uma
 * resposta só para os três casos, então a rota não confirma nada sobre pessoas de fora da
 * organização. É respondida como {@code 404}; o detalhe é constante.
 */
public final class ProjectMemberNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("project.member_not_found");

  public ProjectMemberNotFoundException() {
    super(
        CODE, ErrorCategory.NOT_FOUND, "No active member of this organization has that identity.");
  }
}
