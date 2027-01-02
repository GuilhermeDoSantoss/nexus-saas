package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * Um service principal (um token de integração) chegou a uma rota feita para pessoas, que precisa
 * de um {@code TenantAccess}: um membro com papel.
 *
 * <p>Um service principal nunca é membro e nunca tem papel. Ele só age por uma organização pelo
 * próprio vínculo ({@code IAM-05}, ADR-016), nas rotas de integração que declaram um {@code
 * IntegrationAccess}. Numa rota para pessoas, é negado sejam quais forem os scopes, o vínculo e a
 * organização nomeada; a resposta não depende da organização, então não revela nada sobre ela. O
 * código mantém o nome com que foi publicado.
 */
final class ServicePrincipalNotLinkedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Publicado no catálogo de erros. */
  static final ErrorCode CODE = ErrorCode.of("tenant.service_principal_not_linked");

  ServicePrincipalNotLinkedException() {
    super(
        CODE,
        ErrorCategory.ACCESS_DENIED,
        "This route is for people; integrations act through the integration API.");
  }
}
