package com.guilhermedosantoss.nexus.bootstrap.migration;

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
 * Reports whether the migration lock is held ({@code nexus_migration_lock_held}, OBS-07): 1 while
 * Liquibase's lock is taken, 0 otherwise.
 *
 * <p>Why the application reports it: a migration job killed halfway leaves the lock taken, and the
 * next job waits for it without a time limit. The job is a short-lived process with no telemetry of
 * its own and the new release does not start until the job ends, so during that wait the
 * application of the previous release is the only process that can tell. In a first installation no
 * application is running yet; there the missing-telemetry alert is the signal.
 *
 * <p>The value says only that the lock is held, not for how long: a healthy migration also holds it
 * for a few seconds, and the alert rule decides how long is too long.
 *
 * <p>The database is asked each time the metric is exported (every 15 seconds, and only where the
 * export is enabled), through the restricted lookup function: the runtime role cannot read
 * Liquibase's tables. When the database cannot answer, the value is not a number, never 0: 0 would
 * claim that the lock is free. Other alerts report the unavailable database.
 */
@Component
final class MigrationLockGauge implements MeterBinder {

  static final String METER = "nexus.migration.lock.held";

  private static final Logger LOGGER = LoggerFactory.getLogger(MigrationLockGauge.class);

  private final JdbcClient jdbc;

  MigrationLockGauge(JdbcClient jdbc) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    Gauge.builder(METER, this, MigrationLockGauge::value)
        .description("1 while the Liquibase migration lock is held, 0 otherwise")
        .register(registry);
  }

  double value() {
    try {
      boolean held = jdbc.sql("select lookup.migration_lock_held()").query(Boolean.class).single();
      return held ? 1 : 0;
    } catch (DataAccessException unavailable) {
      // DEBUG: the exporter asks every 15 seconds, and the database being down is reported once by
      // the health check and by the requests that fail.
      LOGGER.debug("The migration lock could not be read", unavailable);
      return Double.NaN;
    }
  }
}
