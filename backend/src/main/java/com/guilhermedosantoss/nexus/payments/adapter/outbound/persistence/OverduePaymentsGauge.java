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
 * Reports how many payments have been without an outcome for longer than they should ({@code
 * nexus_payments_overdue}, PAY-06), of the whole platform and of no one in particular.
 *
 * <p>Why it matters: each one is an organization that cannot buy, and may be one that has already
 * paid. A card whose answer was lost stays like this until a person finds out what happened, and
 * this number is what calls that person.
 *
 * <p>It is read from the payments, and not from what the reconciliation did, so it also rises when
 * the reconciliation is not running. With more than one instance each one reports the same number:
 * the alert takes the largest, and never the sum.
 *
 * <p>The database is asked each time the metric is exported. When it cannot answer, the value is
 * not a number, never 0: 0 would claim that nobody is waiting.
 */
@Component
final class OverduePaymentsGauge implements MeterBinder {

  static final String METER = "nexus.payments.overdue";

  private static final Logger LOG = LoggerFactory.getLogger(OverduePaymentsGauge.class);

  private final JdbcClient jdbc;

  OverduePaymentsGauge(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder(METER, this, OverduePaymentsGauge::value)
        .description("Payments without an outcome for longer than they should")
        .register(registry);
  }

  double value() {
    try {
      return jdbc.sql("select lookup.overdue_payments()").query(Long.class).single();
    } catch (DataAccessException unavailable) {
      // DEBUG: the exporter asks every 15 seconds, and the database being down is reported once by
      // the health check and by the requests that fail.
      LOG.debug("The overdue payments could not be counted", unavailable);
      return Double.NaN;
    }
  }
}
