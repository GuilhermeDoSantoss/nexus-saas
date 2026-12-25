package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads, without any lock, what the plan and usage query needs (ENT-05): the usage counter, every
 * plan period with its catalog limit, and the database instant, all from one statement so they
 * belong to one snapshot. A read never takes the quota lock: answering "how much is used" must not
 * queue behind or ahead of creations and archives (ADR-006 orders writers only).
 *
 * <p>Runs inside the read-only tenant transaction of {@code tenantId}; called outside it, it fails
 * before touching the database.
 */
public interface PlanUsageReader {

  /**
   * @return the reading, or empty when the organization has no usage counter (a broken
   *     provisioning, which the caller fails closed on)
   */
  Optional<Reading> read(TenantId tenantId);

  /**
   * One consistent reading of an organization's plan state.
   *
   * @param activeProjects the usage counter
   * @param periods every plan period, the FREE baseline included
   * @param readAt the database instant of the statement that read them
   */
  record Reading(int activeProjects, List<PlanPeriod> periods, Instant readAt) {

    public Reading {
      periods = List.copyOf(periods);
      Objects.requireNonNull(readAt, "readAt");
    }
  }
}
