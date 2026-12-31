package com.guilhermedosantoss.nexus.payments.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.adapter.outbound.provider.SimulatedScenario;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.testsupport.AuditTrailFault;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * O que a aplicação conta sobre como os pagamentos terminam, contra o que ficou gravado no
 * PostgreSQL: cada desfecho uma vez, com o tempo desde a criação, e só depois do commit.
 *
 * <p>Os contadores são os da aplicação, compartilhados com os outros testes do mesmo contexto: cada
 * asserção é sobre o que mudou, e nunca sobre o total.
 */
@IntegrationTest
class PaymentIndicatorsIntegrationTest extends PaymentJourney {

  @Autowired private MeterRegistry meters;

  private Map<String, Long> before;

  @BeforeEach
  void whatIsAlreadyThere() {
    before = counted();
  }

  /** Perguntar de novo sobre um pagamento confirmado não o aprova de novo. */
  @Test
  void aConfirmedPaymentIsCountedOnceWithItsTime() throws SQLException {
    double seconds = secondsOf("pix", "confirmed");
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(10));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.ACTIVATED);
    theProviderAnnounces(pix, chargeOf(pix));
    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.UNCHANGED);

    assertThat(changes()).containsExactlyEntriesOf(Map.of("outcome pix confirmed", 1L));
    assertThat(secondsOf("pix", "confirmed") - seconds).isBetween(600.0, 660.0);
  }

  /** Um cartão recusado passa por dois estados antes, e nenhum deles é um desfecho. */
  @Test
  void aRefusedCardIsCountedOnce() {
    provider.follow(SimulatedScenario.DECLINED);

    buy(PaymentMethod.CREDIT_CARD);

    assertThat(changes()).containsExactlyEntriesOf(Map.of("outcome credit_card declined", 1L));
  }

  /** O prazo acabou, e o provedor o mostra como não pago. */
  @Test
  void aPixThatNobodyPaidIsCountedAsExpired() throws SQLException {
    provider.follow(SimulatedScenario.PENDING);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(33));

    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);

    assertThat(changes()).containsExactlyEntriesOf(Map.of("outcome pix expired", 1L));
  }

  /**
   * Um pagamento que já terminou fica sabendo da cobrança dele, com dinheiro: a linha muda, e isso
   * não é outro desfecho. O dinheiro é uma divergência, contada uma vez por mais que o provedor o
   * mostre.
   */
  @Test
  void lateMoneyIsCountedAsADivergenceAndNotAsAnotherOutcome() throws SQLException {
    provider.follow(SimulatedScenario.TIMEOUT);
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(40));
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.CLOSED_UNPAID);
    ProviderReference charge = new ProviderReference("ORDE_" + UUID.randomUUID());
    provider.whenAsked(
        reference -> new ChargeObservation.Paid(new ReceivedMoney(pix, charge, Money.brl(4990))));

    for (ConfirmationOutcome expected :
        new ConfirmationOutcome[] {
          ConfirmationOutcome.DIVERGENCE_RECORDED, ConfirmationOutcome.UNCHANGED
        }) {
      theProviderAnnounces(pix, charge);
      isDue(pix);
      assertThat(reconcile.execute(due(a, pix))).contains(expected);
    }

    assertThat(chargeOf(pix)).as("the row changed after its outcome").isEqualTo(charge);
    assertThat(changes())
        .containsExactlyInAnyOrderEntriesOf(
            Map.of("outcome pix expired", 1L, "divergences late_payment", 1L));
  }

  /** O que foi desfeito não aconteceu, e o painel não pode dizer que sim. */
  @Test
  void whatWasRolledBackIsNotCounted() throws SQLException {
    PaymentId pix = buy(PaymentMethod.PIX);
    passed(pix, Duration.ofMinutes(1));
    AuditTrailFault.during(
        a,
        () ->
            assertThatThrownBy(() -> reconcile.execute(due(a, pix)))
                .hasMessageContaining(AuditTrailFault.MESSAGE));

    assertThat(changes()).isEmpty();

    isDue(pix);
    assertThat(reconcile.execute(due(a, pix))).contains(ConfirmationOutcome.ACTIVATED);
    assertThat(changes()).containsExactlyEntriesOf(Map.of("outcome pix confirmed", 1L));
  }

  // --------------------------------------------------------------------------------------- relendo

  /** O que foi contado desde o início do teste, sem o que não mudou. */
  private Map<String, Long> changes() {
    Map<String, Long> changed = new TreeMap<>();
    counted()
        .forEach((series, count) -> {
          long difference = count - before.getOrDefault(series, 0L);
          if (difference != 0) {
            changed.put(series, difference);
          }
        });
    return changed;
  }

  private Map<String, Long> counted() {
    return meters.getMeters().stream()
        .filter(meter ->
            meter.getId().getName().equals("nexus.payments.outcome")
                || meter.getId().getName().equals("nexus.payments.divergences"))
        .collect(
            Collectors.toMap(
                PaymentIndicatorsIntegrationTest::seriesOf,
                PaymentIndicatorsIntegrationTest::count));
  }

  private static String seriesOf(Meter meter) {
    return meter.getId().getName().substring("nexus.payments.".length())
        + meter.getId().getTags().stream()
            .map(tag -> " " + tag.getValue())
            .collect(Collectors.joining());
  }

  private static long count(Meter meter) {
    return meter instanceof Timer timer
        ? timer.count()
        : (long) meter.measure().iterator().next().getValue();
  }

  private double secondsOf(String method, String outcome) {
    return meters
        .get("nexus.payments.outcome")
        .tags("method", method, "outcome", outcome)
        .timer()
        .totalTime(TimeUnit.SECONDS);
  }

  private static ProviderReference chargeOf(PaymentId payment) throws SQLException {
    return new ProviderReference(
        PaymentFixture.texts(
                "select provider_reference from public.payments where id = ?", payment.value())
            .getFirst());
  }
}
