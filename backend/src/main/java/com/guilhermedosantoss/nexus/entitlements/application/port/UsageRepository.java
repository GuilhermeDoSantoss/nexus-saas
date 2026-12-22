package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * Persistence of an organization's usage counter.
 *
 * <p>Tenant-scoped like {@link SubscriptionRepository}. Only opening the counter exists for now;
 * reserving and releasing quota under a lock arrive with {@code ENT-02}.
 */
public interface UsageRepository {

  /** Creates the counter of the organization with zero active projects. */
  void open(TenantId tenantId);
}
