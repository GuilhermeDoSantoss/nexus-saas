package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.organization.OrganizationStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Reads an organization's status and holds it until the transaction ends ({@code ACC-04}): a shared
 * row lock ({@code FOR SHARE}), so a suspension committed concurrently waits for the operation that
 * read the organization as active, and the operation never acts on a status that changed under it.
 * Taken last, after memberships and invitations, in the approved lock order.
 */
public interface OrganizationStatusLock {

  /** The status of the organization of the current tenant transaction, locked for sharing. */
  Optional<OrganizationStatus> lockStatus(TenantId tenantId);
}
