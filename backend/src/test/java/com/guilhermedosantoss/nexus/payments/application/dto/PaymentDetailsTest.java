package com.guilhermedosantoss.nexus.payments.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** What an organization is told about a payment whose result is not known yet. */
class PaymentDetailsTest {

  /**
   * {@code CREATED} is the one that is easy to forget: whoever repeats a request while the first is
   * still talking to the provider finds the payment there, and must not take it for an answer.
   */
  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      names = {"CREATED", "PROCESSING"})
  void nothingIsKnownUntilTheProviderAnswers(PaymentStatus status) {
    assertThat(details(status).resultPending()).isTrue();
  }

  @ParameterizedTest
  @EnumSource(
      value = PaymentStatus.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = {"CREATED", "PROCESSING"})
  void anAnswerOrAPixThatWaitsForThePayerIsAResult(PaymentStatus status) {
    assertThat(details(status).resultPending()).isFalse();
  }

  private static PaymentDetails details(PaymentStatus status) {
    return new PaymentDetails(
        PaymentId.generate(),
        PaidPlan.PRO,
        PaymentMethod.PIX,
        status,
        Money.brl(4990),
        30,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Instant.EPOCH);
  }
}
