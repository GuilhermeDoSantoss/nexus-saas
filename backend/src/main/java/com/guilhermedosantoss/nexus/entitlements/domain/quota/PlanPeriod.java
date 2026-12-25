package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Objects;

/**
 * One period of a plan for an organization, with the limit the catalog gives that plan.
 *
 * <p>The FREE baseline is open-ended; a PRO period is bounded and exists only after a confirmed
 * payment (ENT-01, PAY). {@code suspended} is the GOV-15 status that withdraws a PRO benefit after
 * a confirmed reversal; expiry is not a status, it follows from {@code endsAt}.
 *
 * @param plan the plan of the period
 * @param suspended whether the period is SUSPENDED
 * @param startsAt first instant the period covers
 * @param endsAt first instant it no longer covers, or {@code null} when open-ended
 * @param activeProjectLimit the catalog's active project limit of {@code plan}
 */
public record PlanPeriod(
    PlanCode plan, boolean suspended, Instant startsAt, Instant endsAt, int activeProjectLimit) {

  public PlanPeriod {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(startsAt, "startsAt");
    if (endsAt != null && !endsAt.isAfter(startsAt)) {
      throw new IllegalArgumentException("A period must end after it starts");
    }
    if (activeProjectLimit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project");
    }
  }

  /** Whether the period is in force at {@code instant}: not suspended and covering it. */
  boolean inForceAt(Instant instant) {
    return !suspended && !startsAt.isAfter(instant) && (endsAt == null || endsAt.isAfter(instant));
  }
}
