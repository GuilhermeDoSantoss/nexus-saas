package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A request to buy a plan ({@code PAY-03}). It has no price, no currency and no period: whoever
 * asks chooses what and how to pay, never how much.
 *
 * @param access the resolved access of whoever asks
 * @param idempotencyKey the key of this attempt, as sent; validated by the use case
 * @param plan what to buy
 * @param method how it is paid
 */
public record CreatePaymentCommand(
    TenantAccess access, String idempotencyKey, PaidPlan plan, PaymentMethod method) {

  public CreatePaymentCommand {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
  }

  /** The key is the client's secret for this attempt; it never reaches a log line. */
  @Override
  public String toString() {
    return "CreatePaymentCommand[access=%s, idempotencyKey=<redacted>, plan=%s, method=%s]"
        .formatted(access, plan, method);
  }
}
