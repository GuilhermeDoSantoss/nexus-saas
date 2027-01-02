package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * {@code 409 entitlements.quota_exceeded}: a organização tem tantos projetos ativos quantos o plano
 * em vigor permite (FR-ENT-04). Nada foi criado. É uma recusa de negócio, nunca uma falha técnica:
 * uma espera de lock interrompida ou um banco indisponível respondem {@code 503}, não isto.
 *
 * <p>O detalhe não nomeia o plano nem preço nenhum: é no código estável que um cliente se apoia
 * para explicar o limite, e o plano e o consumo são lidos no endpoint próprio deles (ENT-05).
 */
public final class ProjectQuotaExceededException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("entitlements.quota_exceeded");

  /** Só {@link ProjectQuota} decide isto. */
  ProjectQuotaExceededException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization has reached the limit of active projects of its plan.");
  }
}
