package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A pessoa nomeada não tem membership, ativa ou revogada, nesta organização ({@code ACC-02}).
 *
 * <p>Só é respondida a um membro cujo papel pode administrar membros: qualquer outro papel é
 * recusado antes, com {@code 403}, então esta resposta nunca serve para sondar quem existe. Uma
 * pessoa que só pertence a outra organização não se distingue de uma que não existe: o Row-Level
 * Security esconde da própria consulta as linhas da outra organização.
 */
public final class MemberNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.member_not_found");

  MemberNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The organization has no such member.");
  }
}
