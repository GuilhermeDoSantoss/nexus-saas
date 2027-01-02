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

/** O que se diz a uma organização sobre um pagamento cujo resultado ainda não se sabe. */
class PaymentDetailsTest {

  /**
   * {@code CREATED} é o que é fácil de esquecer: quem repete uma requisição enquanto a primeira
   * ainda fala com o provedor encontra o pagamento ali e não pode tomá-lo por uma resposta.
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
