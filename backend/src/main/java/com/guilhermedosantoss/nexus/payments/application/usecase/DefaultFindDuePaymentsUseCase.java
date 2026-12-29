package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import java.util.List;
import java.util.Objects;

/** Default {@link FindDuePaymentsUseCase}, on the restricted lookup of the queue. */
public final class DefaultFindDuePaymentsUseCase implements FindDuePaymentsUseCase {

  /**
   * How many payments one round treats. They are asked about one after the other, and what was
   * found at the beginning of a long round would be old by the end of it. Whatever is left is still
   * due in the next one, a few seconds later.
   */
  static final int ROUND = 20;

  private final PaymentCheckQueue checks;

  public DefaultFindDuePaymentsUseCase(PaymentCheckQueue checks) {
    this.checks = Objects.requireNonNull(checks, "checks");
  }

  @Override
  public List<DuePayment> execute() {
    return checks.due(ROUND);
  }
}
