package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * O slug escolhido para uma organização nova já é de outra.
 *
 * <p>Faz parte do contrato de {@link OrganizationRepository}: só o banco sabe disso, porque a
 * unicidade é imposta por uma constraint e nunca conferida antes.
 *
 * <p>Revelação aceita de propósito: responder "em uso" diz a quem chama que alguma organização tem
 * este slug, e mais nada (nem qual, nem o nome dela). Todo sistema com endereços únicos globais
 * revela isso. A sondagem sistemática é contida pelo limite de requisições ({@code SEC-02}); o
 * detalhe nunca repete o slug, então a resposta é a mesma para todo valor em uso.
 */
public final class OrganizationSlugUnavailableException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Código estável desta falha; faz parte do contrato público da API. */
  public static final ErrorCode CODE = ErrorCode.of("organization.slug_unavailable");

  public OrganizationSlugUnavailableException(Throwable cause) {
    super(
        CODE,
        ErrorCategory.CONFLICT,
        "The organization slug is already in use. Choose another one.",
        cause);
  }
}
