package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O papel de quem chama na organização mudou entre o início da requisição e o momento em que a
 * mudança pedida foi travada ({@code ACC-02}).
 *
 * <p>A requisição foi autorizada com o papel resolvido na chegada; outro administrador mudou esse
 * papel antes de ela poder agir. Seguir adiante seria decidir com um papel que a pessoa não tem
 * mais, então nada é alterado. Enviar a requisição de novo resolve o papel atual, e a matriz de
 * permissões decide com ele.
 */
public final class MembershipChangedConcurrentlyException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.membership_changed_concurrently");

  MembershipChangedConcurrentlyException() {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "Your role in this organization changed while the request was processed; send it again.");
  }
}
