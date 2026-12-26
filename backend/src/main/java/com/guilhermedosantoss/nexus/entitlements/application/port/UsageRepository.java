package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Persistence of an organization's usage counter.
 *
 * <p>Tenant-scoped like {@link SubscriptionRepository}. This port only opens the counter, when the
 * organization is provisioned; reserving and releasing quota under a lock go through {@link
 * ProjectQuotaRepository} ({@code ENT-02}).
 */
public interface UsageRepository {

  /** Creates the counter of the organization with zero active projects. */
  void open(TenantId tenantId);
}
