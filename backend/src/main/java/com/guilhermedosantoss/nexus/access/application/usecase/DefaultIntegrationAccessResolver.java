package com.guilhermedosantoss.nexus.access.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLink;
import com.guilhermedosantoss.nexus.organizations.application.dto.ServicePrincipalLinkQuery;
import com.guilhermedosantoss.nexus.organizations.application.usecase.FindServicePrincipalLinkUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.ServicePrincipal;
import com.guilhermedosantoss.nexus.shared.application.usecase.IntegrationAccessResolver;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantSuspendedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * The integration access resolver ({@code IAM-05}): the only place that turns the organization of
 * an integration request into an {@link IntegrationAccess}.
 *
 * <p>Order, each step must pass: the link store is asked, at this moment, for an active link of the
 * principal to the requested organization (none: {@link TenantNotFoundException}, whatever the
 * reason); the organization must be active (suspended: {@link TenantSuspendedException}). Only then
 * is the access built, with no role and no person.
 *
 * <p>It reads the link through the use case published by {@code organizations}, the module that
 * owns tenants, memberships and links, exactly as the person resolver reads memberships. Stateless
 * and thread-safe: no cache, no thread-bound value.
 */
public final class DefaultIntegrationAccessResolver implements IntegrationAccessResolver {

  private final FindServicePrincipalLinkUseCase findLink;

  public DefaultIntegrationAccessResolver(FindServicePrincipalLinkUseCase findLink) {
    this.findLink = Objects.requireNonNull(findLink, "findLink");
  }

  @Override
  public IntegrationAccess resolve(ServicePrincipal principal, TenantId requestedTenant) {
    Objects.requireNonNull(principal, "principal");
    Objects.requireNonNull(requestedTenant, "requestedTenant");
    ServicePrincipalLink link =
        findLink
            .execute(new ServicePrincipalLinkQuery(principal, requestedTenant))
            .orElseThrow(TenantNotFoundException::new);
    if (link.organizationSuspended()) {
      throw new TenantSuspendedException();
    }
    return new IntegrationAccess(requestedTenant, principal);
  }
}
