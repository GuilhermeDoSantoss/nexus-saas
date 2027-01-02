package com.guilhermedosantoss.nexus.payments.adapter.inbound.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Uma rodada da reconciliação (PAY-06): um pagamento nunca para os outros, e o que é contado e
 * escrito no log. Que a aplicação de fato a executa está provado em {@code
 * PaymentReconciliationJobIntegrationTest}.
 */
@ExtendWith(OutputCaptureExtension.class)
class PaymentReconciliationJobTest {

  private static final DuePayment FIRST = due();
  private static final DuePayment SECOND = due();
  private static final DuePayment THIRD = due();

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private final List<DuePayment> reconciled = new ArrayList<>();

  /** Uma série que nasce com o primeiro evento não tem nada antes dele com que se comparar. */
  @Test
  void everyOutcomeIsCountedFromZero() {
    job(due -> List.of());

    assertThat(counted())
        .containsOnlyKeys(
            "activated",
            "closed_unpaid",
            "confirmed_without_period",
            "contradicted",
            "divergence_recorded",
            "failed",
            "not_known",
            "unchanged")
        .allSatisfy((outcome, count) -> assertThat(count).isZero());
  }

  @Test
  void aPaymentThatFailsIsReportedAndDoesNotStopTheOthers(CapturedOutput output) {
    PaymentReconciliationJob job =
        job(due -> {
          if (due.equals(SECOND)) {
            throw new IllegalStateException("synthetic failure");
          }
          return List.of(ConfirmationOutcome.ACTIVATED);
        });

    job.round();

    assertThat(reconciled).containsExactly(FIRST, SECOND, THIRD);
    assertThat(counted()).containsEntry("activated", 2.0).containsEntry("failed", 1.0);
    assertThat(output.getOut().lines())
        .anySatisfy(line ->
            assertThat(line)
                .contains("WARN", "Payment " + SECOND.paymentId() + " could not be reconciled"));
    assertThat(output).contains("synthetic failure");
  }

  /**
   * Uma conferência pode ser mais de uma pergunta, e nenhuma das respostas esconde outra (PAY-05).
   */
  @Test
  void eachAnswerAboutAPaymentIsCountedAndReported(CapturedOutput output) {
    job(due ->
            due.equals(FIRST)
                ? List.of(ConfirmationOutcome.ACTIVATED, ConfirmationOutcome.DIVERGENCE_RECORDED)
                : List.of())
        .round();

    assertThat(counted())
        .containsEntry("activated", 1.0)
        .containsEntry("divergence_recorded", 1.0)
        .containsEntry("unchanged", 0.0);
    assertThat(output.getOut().lines().filter(line -> line.contains(FIRST.paymentId().toString())))
        .hasSize(2);
  }

  /** Outro trabalhador está com ele, ou não há nada a descobrir: o provedor não foi consultado. */
  @Test
  void aPaymentThatWasNotAskedAboutIsNotCounted(CapturedOutput output) {
    job(due -> List.of()).round();

    assertThat(reconciled).hasSize(3);
    assertThat(counted()).allSatisfy((outcome, count) -> assertThat(count).isZero());
    assertThat(output.getOut()).doesNotContain(FIRST.paymentId().toString());
  }

  @ParameterizedTest
  @EnumSource(ConfirmationOutcome.class)
  void whatChangedIsWrittenToTheLogAndTheRestIsNot(
      ConfirmationOutcome outcome, CapturedOutput output) {
    job(due -> due.equals(FIRST) ? List.of(outcome) : List.of()).round();

    List<String> lines =
        output
            .getOut()
            .lines()
            .filter(line -> line.contains(FIRST.paymentId().toString()))
            .toList();
    switch (outcome) {
      case ACTIVATED, CONFIRMED_WITHOUT_PERIOD, DIVERGENCE_RECORDED, CLOSED_UNPAID ->
          assertThat(lines)
              .singleElement()
              .satisfies(line -> assertThat(line).contains("INFO", "reconciled: " + outcome));
      case CONTRADICTED, UNCHANGED, NOT_KNOWN -> assertThat(lines).isEmpty();
    }
  }

  /** O framework o relata, e a rodada é medida como uma que não deu certo. */
  @Test
  void aRoundThatCannotFindThePaymentsFails() {
    IllegalStateException failure = new IllegalStateException("synthetic failure");
    PaymentReconciliationJob job =
        new PaymentReconciliationJob(
            () -> {
              throw failure;
            },
            due -> List.of(),
            meters);

    assertThatThrownBy(job::round).isSameAs(failure);
  }

  /** O pagamento em mãos é terminado, e os outros continuam devidos para quem vier depois. */
  @Test
  void anApplicationThatIsClosingTakesNoOtherPayment() {
    PaymentReconciliationJob[] job = new PaymentReconciliationJob[1];
    job[0] =
        job(due -> {
          if (due.equals(SECOND)) {
            job[0].stop();
          }
          return List.of(ConfirmationOutcome.UNCHANGED);
        });

    job[0].round();
    job[0].round();

    assertThat(reconciled).containsExactly(FIRST, SECOND);
    assertThat(counted()).containsEntry("unchanged", 2.0);
  }

  private PaymentReconciliationJob job(
      Function<DuePayment, List<ConfirmationOutcome>> reconciliation) {
    return new PaymentReconciliationJob(
        () -> List.of(FIRST, SECOND, THIRD),
        due -> {
          reconciled.add(due);
          return reconciliation.apply(due);
        },
        meters);
  }

  private Map<String, Double> counted() {
    Map<String, Double> counts = new TreeMap<>();
    meters
        .find(PaymentReconciliationJob.CHECKS_METER)
        .counters()
        .forEach(counter -> counts.put(counter.getId().getTag("outcome"), counter.count()));
    return counts;
  }

  private static DuePayment due() {
    return new DuePayment(new TenantId(UUID.randomUUID()), PaymentId.generate());
  }
}
