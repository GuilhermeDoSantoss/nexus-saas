package com.guilhermedosantoss.nexus.payments.domain.payment;

/**
 * The plans that can be bought. FREE is not one of them, so a charge for it cannot even be written.
 *
 * <p>An enum of this module, and not the one of {@code entitlements}: a module uses another only
 * through its use cases, and what can be bought is narrower than what exists. The names are the
 * codes of the catalog.
 */
public enum PaidPlan {
  PRO
}
