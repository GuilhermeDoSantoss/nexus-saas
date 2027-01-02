package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A organização que a requisição nomeia não é uma em que a identidade possa agir.
 *
 * <p>De propósito, é uma resposta só para várias situações: nenhuma membership, uma membership
 * revogada, uma organização que não existe e uma organização de outra pessoa. Distingui-las
 * permitiria a qualquer pessoa autenticada sondar quais organizações existem e quem saiu de qual. O
 * texto é constante e nunca repete o identificador.
 */
public final class TenantNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Publicado no catálogo de erros. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.not_found");

  public TenantNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The organization was not found.");
  }
}
