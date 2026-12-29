package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * The period that a confirmed payment bought ({@code PAY-04}).
 *
 * @param context the organization that paid. The identity in it did not activate anything: the
 *     platform does, and the audit trail says so
 * @param paymentId the payment, which buys one period and never another
 * @param confirmedAt the instant of the confirmation, when the period begins ({@code GOV-39}): the
 *     organization does not lose the time that the money took to be noticed
 * @param periodDays how many days were bought, as recorded with the payment. Not read from the
 *     catalog again: the catalog may have changed since the organization paid
 */
public record ActivateSubscriptionCommand(
    TenantContext context, UUID paymentId, Instant confirmedAt, int periodDays) {

  public ActivateSubscriptionCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
