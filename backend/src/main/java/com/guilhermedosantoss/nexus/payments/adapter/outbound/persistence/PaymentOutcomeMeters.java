package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Como os pagamentos terminam: os indicadores de aprovação, recusa, expiração, tempo de confirmação
 * e divergência.
 *
 * <ul>
 *   <li>{@code nexus_payments_outcome_seconds}, por meio e desfecho: quantos terminaram assim e
 *       quanto tempo levaram desde a criação. A contagem de {@code confirmed} é a aprovação, e a
 *       distribuição dela é o tempo de confirmação;
 *   <li>{@code nexus_payments_divergences_total}, por motivo: o dinheiro que chegou e não serviu.
 *       {@code duplicate_payment} e {@code another_charge} são os casos de duplicidade.
 * </ul>
 *
 * <p>São contados onde a mudança é gravada, e não por quem a pediu: a compra, a consulta de quem
 * espera na tela, a reconciliação e a notificação passam todas pelo mesmo lugar, e nenhuma pode ser
 * esquecida. O que um operador encerra não passa: ele age no banco, e o que ele fez está na trilha.
 *
 * <p><strong>Toda combinação possível existe desde o início, valendo zero.</strong> Um contador que
 * nasce junto com o primeiro evento já aparece valendo um, e o {@code increase()} do Prometheus,
 * que compara duas leituras, nunca veria esse evento.
 *
 * <p>Os rótulos são de uma lista fechada: nenhum diz qual pagamento, qual organização ou quanto.
 */
@Component
final class PaymentOutcomeMeters {

  static final String OUTCOMES = "nexus.payments.outcome";
  static final String DIVERGENCES = "nexus.payments.divergences";

  // Os limites acompanham o que se espera de cada meio: um cartão responde em segundos, um Pix vale
  // por 30 minutos, e o que a reconciliação descobre pode levar um dia.
  private static final Duration[] LIMITS = {
    Duration.ofSeconds(5),
    Duration.ofSeconds(30),
    Duration.ofMinutes(1),
    Duration.ofMinutes(5),
    Duration.ofMinutes(15),
    Duration.ofMinutes(35),
    Duration.ofHours(1),
    Duration.ofHours(6),
    Duration.ofHours(24)
  };

  private final MeterRegistry meters;

  PaymentOutcomeMeters(MeterRegistry meters) {
    this.meters = Objects.requireNonNull(meters, "meters");
    for (PaymentMethod method : PaymentMethod.values()) {
      Arrays.stream(PaymentStatus.values())
          .filter(status -> isPossible(method, status))
          .forEach(status -> outcome(method, status));
    }
    Arrays.stream(DivergenceReason.values()).forEach(this::divergence);
  }

  /** Um pagamento terminou, e isso já está gravado. */
  void record(PaymentMethod method, PaymentStatus outcome, Duration sinceItWasCreated) {
    outcome(method, outcome).record(sinceItWasCreated);
  }

  /** Um dinheiro que não serviu ao pagamento foi registrado pela primeira vez. */
  void recordDivergence(DivergenceReason reason) {
    divergence(reason).increment();
  }

  /** Um cartão nunca expira: a cobrança acontece na hora (ADR-007, seção 3). */
  private static boolean isPossible(PaymentMethod method, PaymentStatus status) {
    return status.isTerminal() && (status != PaymentStatus.EXPIRED || method == PaymentMethod.PIX);
  }

  private Timer outcome(PaymentMethod method, PaymentStatus status) {
    return Timer.builder(OUTCOMES)
        .description("Payments that ended, and how long each one took since it was created")
        .tag("method", tag(method))
        .tag("outcome", tag(status))
        .serviceLevelObjectives(LIMITS)
        .register(meters);
  }

  private Counter divergence(DivergenceReason reason) {
    return Counter.builder(DIVERGENCES)
        .description("Money that did not fit its payment, by reason")
        .tag("reason", tag(reason))
        .register(meters);
  }

  private static String tag(Enum<?> value) {
    return value.name().toLowerCase(Locale.ROOT);
  }
}
