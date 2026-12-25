package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * What a project quota reservation or release reads and writes (ENT-02, PRJ-04, ADR-006): the
 * organization's usage counter, under a row lock, and its plan periods with their catalog limits.
 *
 * <p>Every method runs inside the read-write tenant transaction of {@code tenantId}; called outside
 * it, it fails before touching the database. A lock taken outside that transaction would end with
 * its statement and protect nothing.
 */
public interface ProjectQuotaRepository {

  /**
   * Locks the usage counter of the organization until the end of the current transaction and reads
   * it. Concurrent reservations of the same organization wait here, one after the other; another
   * organization locks its own row and never waits for this one. The wait is bounded; past the
   * bound the call fails as a transient error.
   *
   * @return the counter and the database clock read right after the lock was acquired (never the
   *     transaction's start time, which a long wait would leave behind), or empty if the
   *     organization has no counter (a broken provisioning, which the caller fails closed on)
   */
  Optional<LockedUsage> lockUsage(TenantId tenantId);

  /**
   * Every plan period of the organization, each with the active project limit the catalog gives its
   * plan. Read without a lock: plan periods only change after the usage counter is locked
   * (ADR-006), so a reservation holding that lock reads periods no one is changing.
   */
  List<PlanPeriod> planPeriods(TenantId tenantId);

  /**
   * Advances the locked counter by one active project. Called only after {@link #lockUsage} in the
   * same transaction.
   *
   * @throws IllegalStateException if no counter was updated
   */
  void addActiveProject(TenantId tenantId);

  /**
   * Takes one active project off the locked counter, never below zero: the floor is part of the
   * same statement. Called only after {@link #lockUsage} in the same transaction.
   *
   * @return {@code true} if the counter went down by one; {@code false} if it was missing or zero
   */
  boolean removeActiveProject(TenantId tenantId);

  /**
   * The counter as locked.
   *
   * @param activeProjects active projects of the organization
   * @param now the database's time of the transaction, the instant of the plan decision
   */
  /**
   * The locked counter and the instant the plan in force is decided at.
   *
   * @param activeProjects active projects as committed by the previous holder of the lock
   * @param lockedAt the database's wall clock read after the lock was acquired (ENT-04, D1)
   */
  record LockedUsage(int activeProjects, Instant lockedAt) {}
}
