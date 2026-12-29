package com.guilhermedosantoss.nexus.payments.adapter.inbound.schedule;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.usecase.FindDuePaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ReconcilePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the reconciliation of payments, one round after the other, inside the application ({@code
 * PAY-06}, GOV-40).
 *
 * <p><b>Nothing here prevents two rounds at the same time</b>, and nothing has to: with two
 * instances of the application, each payment is taken by one of them in the database ({@link
 * ReconcilePaymentUseCase}). Within an instance, a round begins when the previous one has ended.
 *
 * <p><b>One payment never stops the others.</b> A failure is counted, reported with the identifier
 * of the payment, and the round goes on: the payment has a time to be asked about again, written
 * down before the provider was asked or because its check could not be taken. A failure to find the
 * payments ends the round, is reported by the framework, and leaves the round without success in
 * {@code tasks_scheduled_execution_seconds}, which the alert watches.
 *
 * <p>What is counted ({@code nexus_payments_checks_total}) is what each question changed. The
 * series exist from the start, at zero: a counter that is born with its first event is born without
 * a previous value to compare with, and that event would be missed.
 */
@Component
@ConditionalOnProperty(name = "nexus.payments.reconciliation.enabled", havingValue = "true")
class PaymentReconciliationJob {

  static final String CHECKS_METER = "nexus.payments.checks";

  private static final String FAILED = "failed";

  private static final Logger LOG = LoggerFactory.getLogger(PaymentReconciliationJob.class);

  private final FindDuePaymentsUseCase findDuePayments;
  private final ReconcilePaymentUseCase reconcilePayment;
  private final MeterRegistry meters;

  private volatile boolean stopping;

  PaymentReconciliationJob(
      FindDuePaymentsUseCase findDuePayments,
      ReconcilePaymentUseCase reconcilePayment,
      MeterRegistry meters) {
    this.findDuePayments = Objects.requireNonNull(findDuePayments, "findDuePayments");
    this.reconcilePayment = Objects.requireNonNull(reconcilePayment, "reconcilePayment");
    this.meters = Objects.requireNonNull(meters, "meters");
    Arrays.stream(ConfirmationOutcome.values())
        .map(PaymentReconciliationJob::tag)
        .forEach(this::checks);
    checks(FAILED);
  }

  /** One round. The next one begins the configured interval after this one ends. */
  @Scheduled(fixedDelayString = "${nexus.payments.reconciliation.interval}")
  void round() {
    for (DuePayment due : findDuePayments.execute()) {
      if (stopping) {
        return;
      }
      reconcile(due);
    }
  }

  /**
   * The application is closing: the payment being asked about is finished, and no other begins. The
   * ones left are still due, for another instance or for the next start.
   */
  @EventListener(ContextClosedEvent.class)
  void stop() {
    stopping = true;
  }

  private void reconcile(DuePayment due) {
    try {
      reconcilePayment
          .execute(due)
          .ifPresent(outcome -> {
            checks(tag(outcome)).increment();
            report(due.paymentId(), outcome);
          });
    } catch (RuntimeException failure) {
      checks(FAILED).increment();
      LOG.warn("Payment {} could not be reconciled", due.paymentId(), failure);
    }
  }

  private static void report(PaymentId payment, ConfirmationOutcome outcome) {
    switch (outcome) {
      case ACTIVATED, CONFIRMED_WITHOUT_PERIOD, DIVERGENCE_RECORDED, CLOSED_UNPAID ->
          LOG.info("Payment {} reconciled: {}", payment, outcome);
      // The money may be leaving. Nothing else tells anybody about it.
      case CONTRADICTED ->
          LOG.warn("Payment {} is confirmed here and refused or canceled at the provider", payment);
      // The gateway already reports a provider that does not answer.
      case UNCHANGED, NOT_KNOWN -> {}
    }
  }

  private static String tag(ConfirmationOutcome outcome) {
    return outcome.name().toLowerCase(Locale.ROOT);
  }

  private Counter checks(String outcome) {
    return Counter.builder(CHECKS_METER)
        .description("Payments asked about by the reconciliation, by what it changed")
        .tag("outcome", outcome)
        .register(meters);
  }
}
