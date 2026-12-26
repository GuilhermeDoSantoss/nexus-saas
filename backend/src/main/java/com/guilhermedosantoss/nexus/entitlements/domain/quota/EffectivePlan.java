package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The plan in force for an organization at an instant (GOV-15, decided 2026-12-20): a paid period
 * that is not suspended and covers the instant, otherwise the FREE baseline. When paid periods
 * overlap, the one that started last wins.
 *
 * <p>Fails closed: an organization without its FREE baseline is a broken provisioning, never "no
 * limit". Only the decision of the plan in force lives here (ENT-02, ENT-04). Renewal and expiry
 * notices are not implemented: a PRO period comes only from a confirmed payment, which the future
 * {@code payments} module records, and ends at its own date without renewal (GOV-14).
 */
public final class EffectivePlan {

  private EffectivePlan() {}

  /**
   * The period whose plan applies at {@code instant}.
   *
   * @param periods every period of the organization, in any order
   * @param instant the instant of the decision, from the database clock of the transaction
   * @throws IllegalStateException if the organization has no FREE baseline
   */
  public static PlanPeriod at(List<PlanPeriod> periods, Instant instant) {
    Objects.requireNonNull(periods, "periods");
    Objects.requireNonNull(instant, "instant");
    return periods.stream()
        .filter(period -> period.plan() != PlanCode.FREE && period.inForceAt(instant))
        .max(Comparator.comparing(PlanPeriod::startsAt))
        .or(() -> periods.stream().filter(period -> period.plan() == PlanCode.FREE).findFirst())
        .orElseThrow(
            () -> new IllegalStateException("The organization has no FREE baseline period"));
  }
}
