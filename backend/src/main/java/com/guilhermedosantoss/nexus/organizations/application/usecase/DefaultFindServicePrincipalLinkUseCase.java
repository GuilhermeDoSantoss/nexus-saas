package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.port.ServicePrincipalLinkLookup;
import java.util.Objects;
import java.util.Optional;

/**
 * Finds the active link of a service principal to the organization asked for ({@code IAM-05}).
 *
 * <p>A link for any other organization than the one asked for would be a defect of the lookup; it
 * fails as an unexpected error and never becomes access.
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
