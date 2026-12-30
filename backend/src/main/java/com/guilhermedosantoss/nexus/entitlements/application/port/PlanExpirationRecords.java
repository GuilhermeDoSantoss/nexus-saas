package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.UUID;

/**
 * Which paid periods ended, and whether that is already in the audit trail ({@code PAY-06},
 * ADR-012).
 *
 * <p>It answers nothing about the plan in force: that is computed from the dates of the periods
 * ({@link ProjectQuotaRepository#planPeriods}) and changes at the exact instant, recorded or not.
 */
public interface PlanExpirationRecords {

  /**
   * The organizations, of the whole platform, of the {@code limit} periods that ended first and
   * were not recorded. One that has two such periods may be named twice.
   *
   * <p>Outside of any tenant transaction, and only a finding: another instance of the application
   * may record the same end before the caller does.
   */
  List<TenantId> organizationsToRecord(int limit);

  /**
   * Marks as recorded every paid period of the organization that ended and was not, and says which
   * ones they are. Must run inside the tenant transaction of {@code tenantId}, the same that writes
   * their audit events.
   *
   * <p>Each period is answered once in its life, to one caller: a second one waits for the first
   * and finds nothing. An interrupted period is never answered, because its end was recorded when
   * it was interrupted.
   */
  List<UUID> record(TenantId tenantId);
}
