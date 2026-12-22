package com.guilhermedosantoss.nexus.entitlements.domain.plan;

import java.util.Objects;

/**
 * One plan of the catalog, as the database holds it.
 *
 * <p>Invariant: the active project limit is positive. The values are never chosen by code: an
 * instance is only ever restored from the catalog. That is why there is no public constructor
 * taking a limit from anywhere else, and why a client can never set the limit of its own
 * organization: nothing outside the catalog produces a {@code Plan}.
 *
 * @param code which plan
 * @param activeProjectLimit how many projects may be active at the same time
 * @param requiresPayment whether the plan is only activated by a confirmed payment
 */
public record Plan(PlanCode code, int activeProjectLimit, boolean requiresPayment) {

  public Plan {
    Objects.requireNonNull(code, "code");
    if (activeProjectLimit <= 0) {
      throw new IllegalArgumentException("A plan must allow at least one active project: " + code);
    }
  }

  /**
   * Checks that this plan can be given to a new organization without any payment.
   *
   * <p>Provisioning never charges anyone. If the catalog ever said the starting plan needs a
   * payment, starting it would silently give away a paid plan, so the check fails closed instead.
   *
   * @throws IllegalStateException if the plan requires a payment
   */
  public Plan requireStartableWithoutPayment() {
    if (requiresPayment) {
      throw new IllegalStateException(
          "The starting plan must not require a payment, but the catalog says " + code + " does");
    }
    return this;
  }
}
