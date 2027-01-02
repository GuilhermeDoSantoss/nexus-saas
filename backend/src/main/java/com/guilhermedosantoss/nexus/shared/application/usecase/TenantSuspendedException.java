package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Quem chama tem direito à organização, como membro ativo ou como service principal vinculado a ela
 * ({@code IAM-05}), mas ela está suspensa ({@code GOV-15}).
 *
 * <p>A suspensão bloqueia toda operação de negócio da organização, leituras e escritas, para todo
 * papel e todo service principal vinculado. Não é uma decisão de papel; é comunicada como acesso
 * negado, com código estável próprio, e não como "não encontrada": quem chama é membro ou tem um
 * vínculo, então a existência da organização não lhe é segredo, e ele precisa saber por que não
 * consegue trabalhar. Só membros ativos e service principals vinculados recebem esta resposta,
 * então ela não revela nada a mais ninguém.
 */
public final class TenantSuspendedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Publicado no catálogo de erros. */
  public static final ErrorCode CODE = ErrorCode.of("tenant.suspended");

  public TenantSuspendedException() {
    super(CODE, ErrorCategory.ACCESS_DENIED, "The organization is suspended.");
  }
}
