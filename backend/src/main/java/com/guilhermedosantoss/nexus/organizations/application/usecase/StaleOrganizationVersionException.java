package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A mudança foi feita a partir de uma versão da organização que não é mais a gravada ({@code
 * ORG-03}): outra pessoa a mudou antes, ou a precondição enviada não nomeia a versão atual. Nada
 * foi gravado. Quem chama lê a organização de novo, vê o nome e a versão atuais e decide se repete
 * a mudança.
 *
 * <p>É respondida como {@code 412 Precondition Failed}: a precondição {@code If-Match} foi avaliada
 * como falsa (RFC 9110). O detalhe nunca diz qual foi a outra mudança.
 */
public final class StaleOrganizationVersionException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.version_mismatch");

  public StaleOrganizationVersionException() {
    super(
        CODE,
        ErrorCategory.PRECONDITION_FAILED,
        "The organization was changed since it was read; read it again before changing it.");
  }
}
