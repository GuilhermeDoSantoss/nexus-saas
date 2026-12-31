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
 * Executa a reconciliação dos pagamentos, uma rodada depois da outra, dentro da aplicação ({@code
 * PAY-06}, GOV-40).
 *
 * <p><b>Nada aqui impede duas rodadas ao mesmo tempo</b>, e nada precisa impedir: com duas
 * instâncias da aplicação, cada pagamento é tomado por uma delas no banco ({@link
 * ReconcilePaymentUseCase}). Dentro de uma instância, uma rodada começa quando a anterior terminou.
 *
 * <p><b>Um pagamento nunca para os outros.</b> Uma falha é contada, informada com o identificador
 * do pagamento, e a rodada continua: o pagamento já tem uma hora para ser consultado de novo,
 * gravada antes de o provedor ser consultado ou porque a vez dele não pôde ser tomada. Uma falha ao
 * procurar os pagamentos encerra a rodada, é informada pelo framework e deixa a rodada sem sucesso
 * em {@code tasks_scheduled_execution_seconds}, que é o que o alerta observa.
 *
 * <p>O que é contado ({@code nexus_payments_checks_total}) é o que cada pergunta mudou. As séries
 * existem desde o início, valendo zero: um contador que nasce com o primeiro evento nasce sem um
 * valor anterior com que ser comparado, e esse evento se perderia.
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

  /** Uma rodada. A próxima começa o intervalo configurado depois de esta terminar. */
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
   * A aplicação está encerrando: o pagamento que está sendo consultado termina, e nenhum outro
   * começa. Os que sobram continuam vencidos, para outra instância ou para o próximo início.
   */
  @EventListener(ContextClosedEvent.class)
  void stop() {
    stopping = true;
  }

  private void reconcile(DuePayment due) {
    try {
      reconcilePayment
          .execute(due)
          .forEach(outcome -> {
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
      // Já informados: a contradição por quem a registrou, na mesma transação que ouviu a resposta,
      // e o provedor que não responde pelo gateway.
      case CONTRADICTED, NOT_KNOWN, UNCHANGED -> {}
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
