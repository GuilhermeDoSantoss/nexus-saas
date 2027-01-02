package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import java.util.Optional;

/**
 * Lê o vínculo ativo de um service principal com uma organização, antes de existir um contexto de
 * tenant ({@code IAM-05}, ADR-016). Só responde sobre a organização perguntada.
 */
public interface ServicePrincipalLinkLookup {

  /**
   * @return o vínculo, se está ativo, com a situação da organização; vazio em qualquer outro caso
   */
  Optional<ServicePrincipalLink> find(ServicePrincipalLinkQuery query);
}
