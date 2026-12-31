package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Os indicadores de como os pagamentos terminam: o painel e os alertas dependem dos nomes, dos
 * rótulos e do valor inicial. Que cada desfecho gravado no banco é contado uma vez está em {@code
 * PaymentIndicatorsIntegrationTest}.
 */
class PaymentOutcomeMetersTest {

  private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
  private final PaymentOutcomeMeters meters = new PaymentOutcomeMeters(registry);

  /** Só um Pix expira. Uma série impossível no painel levaria alguém a procurar por ela. */
  @Test
  void everyPossibleOutcomeExistsFromTheStartAtZero() {
    assertThat(counted())
        .containsExactlyInAnyOrder(
            "nexus.payments.outcome method=pix outcome=confirmed 0",
            "nexus.payments.outcome method=pix outcome=declined 0",
            "nexus.payments.outcome method=pix outcome=expired 0",
            "nexus.payments.outcome method=pix outcome=canceled 0",
            "nexus.payments.outcome method=credit_card outcome=confirmed 0",
            "nexus.payments.outcome method=credit_card outcome=declined 0",
            "nexus.payments.outcome method=credit_card outcome=canceled 0",
            "nexus.payments.outcome method=debit_card outcome=confirmed 0",
            "nexus.payments.outcome method=debit_card outcome=declined 0",
            "nexus.payments.outcome method=debit_card outcome=canceled 0",
            "nexus.payments.divergences reason=late_payment 0",
            "nexus.payments.divergences reason=amount_mismatch 0",
            "nexus.payments.divergences reason=another_charge 0",
            "nexus.payments.divergences reason=duplicate_payment 0");
  }

  /** O tempo cai na faixa certa, e só na série do meio e do desfecho dele. */
  @Test
  void anOutcomeIsCountedWithItsTime() {
    meters.record(PaymentMethod.PIX, PaymentStatus.CONFIRMED, Duration.ofSeconds(90));

    assertThat(counted())
        .filteredOn(line -> !line.endsWith(" 0"))
        .containsExactly("nexus.payments.outcome method=pix outcome=confirmed 1");
    Timer timer =
        registry
            .get("nexus.payments.outcome")
            .tags("method", "pix", "outcome", "confirmed")
            .timer();
    assertThat(timer.totalTime(TimeUnit.SECONDS)).isEqualTo(90);
    assertThat(
            Arrays.stream(timer.takeSnapshot().histogramCounts())
                .collect(
                    Collectors.toMap(
                        bucket -> Duration.ofNanos((long) bucket.bucket()), CountAtBucket::count)))
        .containsEntry(Duration.ofMinutes(1), 0.0)
        .containsEntry(Duration.ofMinutes(5), 1.0);
  }

  @Test
  void aDivergenceIsCountedByItsReason() {
    meters.recordDivergence(DivergenceReason.DUPLICATE_PAYMENT);

    assertThat(counted())
        .filteredOn(line -> !line.endsWith(" 0"))
        .containsExactly("nexus.payments.divergences reason=duplicate_payment 1");
  }

  /**
   * Cada série como {@code nome rótulo=valor contagem}, sem as faixas do histograma, que este
   * registro de teste publica como medidores à parte.
   */
  private List<String> counted() {
    return registry.getMeters().stream()
        .filter(meter -> !meter.getId().getName().endsWith(".histogram"))
        .map(meter -> {
          String tags =
              meter.getId().getTags().stream()
                  .map((Tag tag) -> tag.getKey() + "=" + tag.getValue())
                  .collect(Collectors.joining(" "));
          double count =
              meter instanceof Timer timer
                  ? timer.count()
                  : meter.measure().iterator().next().getValue();
          return "%s %s %.0f".formatted(meter.getId().getName(), tags, count);
        })
        .toList();
  }
}
