package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Informa o que, nos pagamentos, espera por alguém ({@code PAY-06}), na plataforma inteira e sem
 * dizer de quem é:
 *
 * <ul>
 *   <li>{@code nexus_payments_overdue}: pagamentos sem desfecho há mais tempo do que deveriam. Cada
 *       um é uma organização que não consegue comprar, e que talvez já tenha pago. Um cartão cuja
 *       resposta se perdeu fica assim até uma pessoa descobrir o que aconteceu;
 *   <li>{@code nexus_payments_divergences_untreated}: dinheiro que não serviu ao pagamento e sobre
 *       o qual ninguém registrou o que foi feito. Cada um é dinheiro de um cliente que não comprou
 *       nada;
 *   <li>{@code nexus_payments_contradictions_untreated}: pagamentos confirmados que o provedor
 *       passou a negar e que ninguém apurou. Em cada um, o dinheiro talvez não esteja mais lá, e o
 *       PRO que ele comprou, se ainda corre, continua valendo;
 *   <li>{@code nexus_payments_open}: pagamentos que ainda não têm desfecho, vencidos ou não. É o
 *       único que não pede ação: um Pix recém-criado está aberto, e isso é o esperado.
 * </ul>
 *
 * <p>São esses números que chamam a pessoa. Eles são lidos dos pagamentos, e não do que a
 * reconciliação fez: por isso também sobem quando ela não está rodando, e descem quando, e só
 * quando, a situação termina. Com mais de uma instância, cada uma informa o mesmo número: um alerta
 * usa o maior, e nunca a soma.
 *
 * <p>O banco é consultado a cada vez que as métricas são exportadas. Quando ele não consegue
 * responder, o valor é "não é um número", e nunca 0: 0 afirmaria que ninguém está esperando. São
 * quatro perguntas em sequência, cada uma com o limite de tempo de qualquer consulta: com o banco
 * preso, uma exportação pode demorar mais do que o intervalo entre duas, e a seguinte atrasa.
 */
@Component
final class PaymentsAwaitingAttentionGauges implements MeterBinder {

  static final String OVERDUE = "nexus.payments.overdue";
  static final String UNTREATED_DIVERGENCES = "nexus.payments.divergences.untreated";
  static final String UNTREATED_CONTRADICTIONS = "nexus.payments.contradictions.untreated";
  static final String OPEN = "nexus.payments.open";

  private static final Logger LOG = LoggerFactory.getLogger(PaymentsAwaitingAttentionGauges.class);

  private final JdbcClient jdbc;

  PaymentsAwaitingAttentionGauges(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    gauge(
        registry,
        OVERDUE,
        "Payments without an outcome for longer than they should",
        "select lookup.overdue_payments()");
    gauge(
        registry,
        UNTREATED_DIVERGENCES,
        "Money that did not fit its payment and that nobody treated yet",
        "select lookup.untreated_divergences()");
    gauge(
        registry,
        UNTREATED_CONTRADICTIONS,
        "Confirmed payments that the provider now denies and that nobody looked into yet",
        "select lookup.untreated_contradictions()");
    gauge(
        registry,
        OPEN,
        "Payments that have no outcome yet, late or not",
        "select lookup.open_payments()");
  }

  private void gauge(MeterRegistry registry, String name, String description, String question) {
    Gauge.builder(name, this, gauges -> gauges.count(question))
        .description(description)
        .register(registry);
  }

  private double count(String question) {
    try {
      return jdbc.sql(question).query(Long.class).single();
    } catch (DataAccessException unavailable) {
      // DEBUG: o exportador pergunta a cada 15 segundos, e o banco fora do ar já é informado uma
      // vez pela verificação de saúde e pelas requisições que falham.
      LOG.debug("What waits for attention could not be counted", unavailable);
      return Double.NaN;
    }
  }
}
