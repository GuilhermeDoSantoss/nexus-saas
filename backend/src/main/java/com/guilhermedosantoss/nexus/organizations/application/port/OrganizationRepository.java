package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.domain.organization.Organization;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * Stores and reads organizations ({@code ORG-01}).
 *
 * <p>Tenant-scoped: every method must run inside the tenant transaction of the organization it
 * names ({@code TenantTransactionRunner}), and an implementation refuses to run otherwise. That is
 * how a new organization is written under Row-Level Security: the transaction is bound to the new
 * identifier first, and the row is accepted only because its {@code id} equals the bound tenant.
 * Outside such a transaction, or bound to another tenant, an organization does not exist.
 *
 * <p>Deliberately small. There is no listing, search, update or deletion: the runtime role cannot
 * list organizations by design, and changing or suspending one belongs to the organization
 * administration capability, which will add exactly the operation it needs, with its grant.
 */
public interface OrganizationRepository {

  /**
   * Stores a new organization.
   *
   * <p>Uniqueness of the slug is decided by the database at insert time, never by a read made
   * beforehand: two concurrent requests for the same slug end with exactly one organization, and
   * the other receives the exception below.
   *
   * @param organization a newly created organization (active, version 0)
   * @throws OrganizationSlugUnavailableException if another organization already holds the slug
   * @throws IllegalArgumentException if the organization is not new
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code organization.id()} is active
   */
  void add(Organization organization);

  /**
   * The organization with this identifier, if it is the tenant of the current transaction.
   *
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code id} is active
   */
  Optional<Organization> findById(TenantId id);
}
