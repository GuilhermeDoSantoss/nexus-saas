package com.guilhermedosantoss.nexus.entitlements.domain.plan;

/**
 * The plans the product offers, by code.
 *
 * <p>The constants are the codes of the {@code plans} catalog, which the database restricts to the
 * same set; a parity test fails if the two diverge. The order of the constants means nothing.
 */
public enum PlanCode {
  /** The plan every organization starts on: no card, no payment. */
  FREE,

  /** The paid plan, activated only by a confirmed payment. */
  PRO;

  /**
   * The plan a new organization starts on. Provisioning asks this method instead of naming FREE
   * itself, so the rule has one home.
   */
  public static PlanCode startingPlan() {
    return FREE;
  }
}
