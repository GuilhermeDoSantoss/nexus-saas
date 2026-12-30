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
 * Reports what about payments waits for somebody to act ({@code PAY-06}), of the whole platform and
 * of no one in particular:
 *
 * <ul>
 *   <li>{@code nexus_payments_overdue}: payments without an outcome for longer than they should.
 *       Each one is an organization that cannot buy, and may be one that has already paid. A card
 *       whose answer was lost stays like this until a person finds out what happened;
 *   <li>{@code nexus_payments_divergences_untreated}: money that did not fit its payment and about
 *       which nobody recorded what was done. Each one is money of a customer that bought nothing.
 * </ul>
 *
 * <p>These numbers are what calls that person. They are read from the payments, and not from what
 * the reconciliation did, so they also rise when it is not running, and they go down when, and only
 * when, the situation is over. With more than one instance each one reports the same number: an
 * alert takes the largest, and never the sum.
 *
 * <p>The database is asked each time the metrics are exported. When it cannot answer, the value is
 * not a number, never 0: 0 would claim that nobody is waiting.
 */
@Component
final class PaymentsAwaitingAttentionGauges implements MeterBinder {

  static final String OVERDUE = "nexus.payments.overdue";
  static final String UNTREATED_DIVERGENCES = "nexus.payments.divergences.untreated";

  private static final Logger LOG = LoggerFactory.getLogger(PaymentsAwaitingAttentionGauges.class);

  private final JdbcClient jdbc;

  PaymentsAwaitingAttentionGauges(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder(OVERDUE, this, gauges -> gauges.count("select lookup.overdue_payments()"))
        .description("Payments without an outcome for longer than they should")
        .register(registry);
    Gauge.builder(
            UNTREATED_DIVERGENCES,
            this,
            gauges -> gauges.count("select lookup.untreated_divergences()"))
        .description("Money that did not fit its payment and that nobody treated yet")
        .register(registry);
  }

  private double count(String question) {
    try {
      return jdbc.sql(question).query(Long.class).single();
    } catch (DataAccessException unavailable) {
      // DEBUG: the exporter asks every 15 seconds, and the database being down is reported once by
      // the health check and by the requests that fail.
      LOG.debug("What waits for attention could not be counted", unavailable);
      return Double.NaN;
    }
  }
}
