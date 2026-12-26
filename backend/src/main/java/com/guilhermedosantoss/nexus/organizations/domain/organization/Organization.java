package com.guilhermedosantoss.nexus.organizations.domain.organization;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * Aggregate root of an organization: the customer company and the unit of data isolation.
 *
 * <p><b>Identity.</b> The organization is identified by its {@link TenantId}. Every tenant-scoped
 * row of the platform carries that value, and Row-Level Security compares it with the tenant bound
 * to the transaction, so the organization's identifier and the tenant identifier must be the same
 * value: a separate identifier would need a mapping that could be wrong.
 *
 * <p><b>Invariants.</b>
 *
 * <ul>
 *   <li>Name and slug are always valid (their types cannot hold anything else).
 *   <li>A new organization is {@link OrganizationStatus#ACTIVE} at version 0.
 *   <li>The status changes only through {@link #suspend()} and {@link #reactivate()}, and only
 *       between different states: suspending a suspended organization is a conflict, not a no-op,
 *       so a duplicated command is visible instead of silently succeeding.
 *   <li>The version is the optimistic concurrency token of the stored row. It never decreases; it
 *       is advanced by the store when a change is written, never by the domain, so the value always
 *       says which stored row this object was read from.
 *   <li>The slug never changes. Renaming a slug would break links and references held outside the
 *       platform; if the product ever needs it, it is a decision of its own.
 *   <li>The name is the only setting ({@code ORG-03}, FR-ORG-06): {@link #rename} changes it, and
 *       only while the organization is active; a suspended organization changes nothing until it is
 *       reactivated ({@code GOV-15}).
 * </ul>
 *
 * <p><b>Not here, on purpose.</b> Who may create, suspend or reactivate an organization, and what
 * suspension blocks, belong to the use cases of the organization capabilities (provisioning,
 * administration) and to authorization. Members, plans and the creation time are not part of this
 * aggregate: memberships are their own aggregate, the plan belongs to {@code entitlements}, and the
 * creation time is set by the database, where it cannot be supplied by the caller.
 *
 * <p>Equality is identity: two instances with the same {@link TenantId} are the same organization,
 * possibly read at different versions.
 */
public final class Organization {

  private final TenantId id;
  private OrganizationName name;
  private final OrganizationSlug slug;
  private OrganizationStatus status;
  private final long version;

  private Organization(
      TenantId id,
      OrganizationName name,
      OrganizationSlug slug,
      OrganizationStatus status,
      long version) {
    this.id = Objects.requireNonNull(id, "id");
    this.name = Objects.requireNonNull(name, "name");
    this.slug = Objects.requireNonNull(slug, "slug");
    this.status = Objects.requireNonNull(status, "status");
    if (version < 0) {
      throw new IllegalArgumentException("The version of an organization is never negative");
    }
    this.version = version;
  }

  /**
   * A new organization: active, version 0. The identifier is chosen by the caller (a fresh {@link
   * TenantId}) because the tenant transaction that stores the organization must be bound to it
   * before the row exists.
   */
  public static Organization create(TenantId id, OrganizationName name, OrganizationSlug slug) {
    return new Organization(id, name, slug, OrganizationStatus.ACTIVE, 0L);
  }

  /**
   * An organization read back from the store, exactly as stored. Only persistence adapters call
   * this; it validates nulls and the version, and trusts the rest to the value types and to the
   * table's constraints.
   */
  public static Organization restore(
      TenantId id,
      OrganizationName name,
      OrganizationSlug slug,
      OrganizationStatus status,
      long version) {
    return new Organization(id, name, slug, status, version);
  }

  /**
   * Stops the organization as a whole. The rule (a change to the current state is refused) is the
   * same the lifecycle procedure applies in the database (ORG-04): the application has no write
   * path for the status, so the procedure is what runs in production, and this method states the
   * domain rule it mirrors.
   *
   * @throws InvalidOrganizationStatusTransitionException if it is already suspended
   */
  public void suspend() {
    transitionTo(OrganizationStatus.SUSPENDED);
  }

  /**
   * Lets a suspended organization operate again.
   *
   * @throws InvalidOrganizationStatusTransitionException if it is already active
   */
  public void reactivate() {
    transitionTo(OrganizationStatus.ACTIVE);
  }

  /**
   * Gives the organization another display name.
   *
   * @return {@code false} when the name is already {@code newName}: nothing changes, so there is
   *     nothing to store or audit
   * @throws OrganizationNotActiveException if the organization is suspended
   * @throws NullPointerException if {@code newName} is null
   */
  public boolean rename(OrganizationName newName) {
    Objects.requireNonNull(newName, "newName");
    if (status != OrganizationStatus.ACTIVE) {
      throw new OrganizationNotActiveException();
    }
    if (name.equals(newName)) {
      return false;
    }
    name = newName;
    return true;
  }

  private void transitionTo(OrganizationStatus target) {
    if (status == target) {
      throw new InvalidOrganizationStatusTransitionException();
    }
    status = target;
  }

  public TenantId id() {
    return id;
  }

  public OrganizationName name() {
    return name;
  }

  public OrganizationSlug slug() {
    return slug;
  }

  public OrganizationStatus status() {
    return status;
  }

  public long version() {
    return version;
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Organization that && id.equals(that.id);
  }

  @Override
  public int hashCode() {
    return id.hashCode();
  }

  /** Identifier and status only: the name and the slug are customer data and stay out of logs. */
  @Override
  public String toString() {
    return "Organization[id=" + id + ", status=" + status + ", version=" + version + "]";
  }
}
