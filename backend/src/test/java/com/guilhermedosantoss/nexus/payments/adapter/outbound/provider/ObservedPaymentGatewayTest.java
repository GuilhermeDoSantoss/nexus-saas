package com.guilhermedosantoss.nexus.payments.adapter.outbound.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * What is seen of every call to a provider (PAY-03): one measure per call, named by how it ended, a
 * warning for each one that left a doubt, and the reference of each charge that exists, without
 * anything that could pay or identify a customer.
 */
@ExtendWith(OutputCaptureExtension.class)
class ObservedPaymentGatewayTest {

  private static final ProviderReference REFERENCE = new ProviderReference("CHARGE-1");
  private static final String CODE = "codigo que paga";
  private static final Payment PAYMENT =
      Payment.create(
          new TenantId(UUID.randomUUID()),
          new IdentityId(UUID.randomUUID()),
          new PurchaseTerms(PaidPlan.PRO, Money.brl(4990), 30),
          PaymentMethod.CREDIT_CARD,
          Optional.empty());

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

  static Stream<Arguments> outcomes() {
    return Stream.of(
        Arguments.of(
            new ChargeOutcome.AwaitingPayer(
                REFERENCE, new PixCode(CODE), Instant.parse("2026-12-29T15:00:00Z")),
            "awaiting_payer",
            ""),
        Arguments.of(new ChargeOutcome.InProgress(REFERENCE), "in_progress", ""),
        Arguments.of(new ChargeOutcome.Declined(Optional.of(REFERENCE)), "declined", ""),
        Arguments.of(new ChargeOutcome.Declined(Optional.empty()), "declined", ""),
        Arguments.of(
            new ChargeOutcome.NotCreated(), "not_created", "The provider could not be asked"),
        Arguments.of(
            new ChargeOutcome.Unknown(), "unknown", "Nobody knows whether the charge of payment"));
  }

  @ParameterizedTest
  @MethodSource("outcomes")
  void aRequestedChargeIsMeasuredByItsOutcome(
      ChargeOutcome outcome, String tag, String warning, CapturedOutput output) {
    ChargeOutcome answer = observed(() -> outcome, null).requestCharge(PAYMENT);

    assertThat(answer).isSameAs(outcome);
    assertMeasured("request_charge", tag);
    if (warning.isEmpty()) {
      assertThat(output).doesNotContain("WARN");
    } else {
      assertThat(output).contains("WARN", warning, PAYMENT.id().toString());
    }
    assertThat(output).doesNotContain(CODE, PAYMENT.tenantId().toString());
  }

  static Stream<ChargeOutcome> answersThatIdentifyTheCharge() {
    return Stream.of(
        new ChargeOutcome.AwaitingPayer(
            REFERENCE, new PixCode(CODE), Instant.parse("2026-12-29T15:00:00Z")),
        new ChargeOutcome.InProgress(REFERENCE),
        new ChargeOutcome.Declined(Optional.of(REFERENCE)));
  }

  /**
   * The provider can only be asked by its own reference. Between this answer and the second
   * transaction the log is the only place that has it, and the transaction can fail.
   */
  @ParameterizedTest
  @MethodSource("answersThatIdentifyTheCharge")
  void theReferenceOfAChargeIsInTheLogBeforeAnybodyStoresIt(
      ChargeOutcome outcome, CapturedOutput output) {
    observed(() -> outcome, null).requestCharge(PAYMENT);

    assertThat(output)
        .contains("INFO", PAYMENT.id().toString(), REFERENCE.value())
        .doesNotContain(CODE);
  }

  static Stream<Arguments> observations() {
    return Stream.of(
        Arguments.of(
            new ChargeObservation.Paid(new ReceivedMoney(PAYMENT.id(), REFERENCE, Money.brl(4990))),
            "paid"),
        Arguments.of(new ChargeObservation.Pending(PAYMENT.id()), "pending"),
        Arguments.of(new ChargeObservation.Declined(PAYMENT.id()), "declined"),
        Arguments.of(new ChargeObservation.Canceled(PAYMENT.id()), "canceled"),
        Arguments.of(new ChargeObservation.Unknown(), "unknown"));
  }

  @ParameterizedTest
  @MethodSource("observations")
  void aReadingIsMeasuredByWhatWasSeen(
      ChargeObservation observation, String tag, CapturedOutput output) {
    ChargeObservation answer = observed(null, () -> observation).findCharge(REFERENCE);

    assertThat(answer).isSameAs(observation);
    assertMeasured("find_charge", tag);
    if (tag.equals("unknown")) {
      assertThat(output).contains("WARN", "did not say what happened", REFERENCE.value());
    } else {
      assertThat(output).doesNotContain("WARN");
    }
  }

  /** A defect of the gateway is counted and goes on to whoever called. */
  @Test
  void aDefectIsMeasuredReportedAndNotSwallowed(CapturedOutput output) {
    RuntimeException defect = new IllegalStateException("defect injected");

    assertThatThrownBy(() ->
            observed(
                    () -> {
                      throw defect;
                    },
                    null)
                .requestCharge(PAYMENT))
        .isSameAs(defect);
    assertMeasured("request_charge", "failed");
    // The charge may have been made before the defect, and the payment is left in doubt.
    assertThat(output)
        .contains("WARN", "Nobody knows whether the charge of payment", PAYMENT.id().toString());
  }

  /** The provider is not even reached, and a defect of ours is not measured as one of its calls. */
  @Test
  void nothingIsAskedWhileATransactionIsOpen() {
    PaymentGateway gateway =
        observed(
            () -> {
              throw new AssertionError("The charge was requested");
            },
            () -> {
              throw new AssertionError("The charge was asked about");
            });
    TransactionSynchronizationManager.setActualTransactionActive(true);
    try {
      assertThatThrownBy(() -> gateway.requestCharge(PAYMENT))
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("A transaction is open and the payment provider can take seconds");
      assertThatThrownBy(() -> gateway.findCharge(REFERENCE))
          .isInstanceOf(IllegalStateException.class);
    } finally {
      TransactionSynchronizationManager.setActualTransactionActive(false);
    }
    assertThat(meters.getMeters()).isEmpty();
  }

  @Test
  void theProviderOfThePaymentsIsTheOneBehind() {
    assertThat(observed(null, null).provider()).isEqualTo(PaymentProvider.SIMULATED);
  }

  /** One series, one call, and only the three labels, none of which grows with the customers. */
  private void assertMeasured(String operation, String outcome) {
    assertThat(meters.getMeters()).hasSize(1);
    Timer timer = meters.get(ObservedPaymentGateway.REQUESTS_METER).timer();
    assertThat(timer.count()).isEqualTo(1);
    Meter.Id id = timer.getId();
    assertThat(id.getTags()).hasSize(3);
    assertThat(id.getTag("provider")).isEqualTo("simulated");
    assertThat(id.getTag("operation")).isEqualTo(operation);
    assertThat(id.getTag("outcome")).isEqualTo(outcome);
  }

  private PaymentGateway observed(
      Supplier<ChargeOutcome> outcome, Supplier<ChargeObservation> observation) {
    return new ObservedPaymentGateway(
        new PaymentGateway() {
          @Override
          public PaymentProvider provider() {
            return PaymentProvider.SIMULATED;
          }

          @Override
          public ChargeOutcome requestCharge(Payment payment) {
            assertThat(payment).isSameAs(PAYMENT);
            return outcome.get();
          }

          @Override
          public ChargeObservation findCharge(ProviderReference reference) {
            assertThat(reference).isEqualTo(REFERENCE);
            return observation.get();
          }
        },
        meters);
  }
}
