package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * Encontra o vínculo ativo de um service principal com a organização perguntada ({@code IAM-05}).
 *
 * <p>Um vínculo com uma organização diferente da perguntada seria um defeito da consulta; falha
 * como erro inesperado e nunca vira acesso.
 */
public final class DefaultFindServicePrincipalLinkUseCase
    implements FindServicePrincipalLinkUseCase {

  private final ServicePrincipalLinkLookup lookup;

  public DefaultFindServicePrincipalLinkUseCase(ServicePrincipalLinkLookup lookup) {
    this.lookup = Objects.requireNonNull(lookup, "lookup");
  }

  @Override
  public Optional<ServicePrincipalLink> execute(ServicePrincipalLinkQuery query) {
    Objects.requireNonNull(query, "query");
    Optional<ServicePrincipalLink> link = lookup.find(query);
    link.ifPresent(found -> {
      if (!found.tenantId().equals(query.tenantId())) {
        throw new IllegalStateException("Link lookup answered for another organization");
      }
    });
    return link;
  }
}
