package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The plan an organization is on and how much of it is used (ENT-05), as of one instant. No
 * financial data: no price, no payment, no provider reference (decision D3); the period dates are
 * shown to every member because they say until when the limits apply.
 *
 * @param plan the plan in force at {@code asOf}
 * @param periodStartsAt when the paid period in force started; empty on the FREE baseline
 * @param periodEndsAt when the paid period in force ends; empty on the FREE baseline
 * @param activeProjectLimit the active project limit of the plan in force
 * @param activeProjects active projects now
 * @param slotsLeft how many more projects fit; zero when full or over the limit
 * @param overLimit whether the organization holds more active projects than its plan allows, as
 *     after a PRO period that ended (ADR-012): projects stay, creation waits for archiving
 * @param asOf the database instant the answer was computed at
 */
public record EntitlementSummary(
    PlanCode plan,
    Optional<Instant> periodStartsAt,
    Optional<Instant> periodEndsAt,
    int activeProjectLimit,
    int activeProjects,
    int slotsLeft,
    boolean overLimit,
    Instant asOf) {

  public EntitlementSummary {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(periodStartsAt, "periodStartsAt");
    Objects.requireNonNull(periodEndsAt, "periodEndsAt");
    Objects.requireNonNull(asOf, "asOf");
  }
}
