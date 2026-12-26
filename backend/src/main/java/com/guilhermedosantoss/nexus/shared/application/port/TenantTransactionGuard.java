package com.guilhermedosantoss.nexus.shared.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Lets a persistence adapter refuse to run outside the transaction of the tenant it was asked to
 * serve.
 *
 * <p>Row-Level Security already returns nothing when no tenant is bound, so this guard is not what
 * protects the data. It exists to turn a silent "zero rows" into an immediate, diagnosable failure:
 * a repository called outside {@link TenantTransactionRunner}, or with a tenant that differs from
 * the one bound to the transaction, is a defect in the calling code and must not look like an empty
 * result.
 *
 * <p>Every tenant-scoped repository method calls {@link #requireActive(TenantId)} before its first
 * statement, passing the tenant it received as an argument.
 */
public interface TenantTransactionGuard {

  /**
   * Verifies that the calling thread is inside a transaction opened by {@link
   * TenantTransactionRunner} for exactly this tenant. A read-only transaction opened by {@link
   * IntegrationTransactionRunner} for the same organization satisfies it too: it binds the
   * organization the same way, so the integration reads reuse the tenant-scoped repositories.
   *
   * <p>The check is made in memory and costs no database round trip. When it fails inside an active
   * transaction, that transaction can only roll back.
   *
   * @param tenantId tenant the caller is about to read or write
   * @throws TenantTransactionViolationException if no tenant transaction is active or it belongs to
   *     another tenant
   */
  void requireActive(TenantId tenantId);
}
