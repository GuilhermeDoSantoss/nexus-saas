package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.OrganizationDetails;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;

/**
 * Default {@link GetOrganizationUseCase}: the permission matrix, then one read-only tenant
 * transaction that reads the organization of the context. Row-Level Security limits the read to
 * that organization; the role in the answer is the one resolved for this request.
 */
public final class DefaultGetOrganizationUseCase implements GetOrganizationUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final OrganizationRepository organizations;

  public DefaultGetOrganizationUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      OrganizationRepository organizations) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.organizations = Objects.requireNonNull(organizations, "organizations");
  }

  @Override
  public OrganizationDetails execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.ORGANIZATION_READ, ResourceFacts.none());
    Organization organization =
        transactions.read(
            access.context(),
            () ->
                organizations
                    .findById(access.context().tenantId())
                    // The resolver found the organization a moment ago and organizations are
                    // never deleted; absent here means it is not this transaction's to see.
                    .orElseThrow(TenantNotFoundException::new));
    return OrganizationViews.details(organization, organization.version(), access.role());
  }
}
