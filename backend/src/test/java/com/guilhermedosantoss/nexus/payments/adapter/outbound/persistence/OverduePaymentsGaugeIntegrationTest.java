package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.migration.DatabaseMigrations;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The number behind the alert of a payment without an outcome (PAY-06), read as the runtime role.
 * On a database of its own, because it is one number for the whole platform and other tests leave
 * payments open.
 */
@Tag("integration")
class OverduePaymentsGaugeIntegrationTest {

  private PostgresTestDatabase database;
  private JdbcClient runtime;

  /** Held here, as the application holds its bean: the registry only has a weak reference to it. */
  private OverduePaymentsGauge measured;

  private Gauge gauge;

  @BeforeEach
  void aNewInstallation() {
    database = PostgresTestDatabase.provisionedWithoutMigrations();
    DatabaseMigrations.apply(
        database.jdbcUrl(),
        PostgresTestDatabase.MIGRATION_ROLE,
        database.migrationPassword(),
        DatabaseMigrations.CHANGELOG);
    runtime =
        JdbcClient.create(
            new DriverManagerDataSource(
                database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword()));
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    measured = new OverduePaymentsGauge(runtime);
    measured.bindTo(meters);
    gauge = meters.get("nexus.payments.overdue").gauge();
  }

  @AfterEach
  void discardIt() {
    database.stop();
  }

  /**
   * Fifteen minutes from the deadline for a Pix, which until then waits for its payer, and from the
   * creation for a card. Each payment is of another organization, and the runtime role still sees
   * none of them.
   */
  @Test
  void whatHasBeenWithoutAnOutcomeForTooLongIsCounted() throws SQLException {
    assertThat(gauge.value()).isZero();

    payment("PIX", "AWAITING_PAYMENT", "44 minutes");
    payment("PIX", "PROCESSING", "44 minutes");
    payment("CREDIT_CARD", "PROCESSING", "14 minutes");
    payment("DEBIT_CARD", "CREATED", "14 minutes");
    payment("PIX", "EXPIRED", "10 days");
    payment("CREDIT_CARD", "DECLINED", "10 days");
    payment("CREDIT_CARD", "CONFIRMED", "10 days");
    assertThat(gauge.value()).as("still on time, or over").isZero();

    payment("PIX", "AWAITING_PAYMENT", "46 minutes");
    payment("PIX", "PROCESSING", "46 minutes");
    payment("CREDIT_CARD", "PROCESSING", "16 minutes");
    payment("DEBIT_CARD", "CREATED", "16 minutes");
    assertThat(gauge.value()).isEqualTo(4);

    execute(
        "update public.payments set status = 'DECLINED' where method = 'CREDIT_CARD'"
            + " and status = 'PROCESSING' and created_at < now() - interval '15 minutes'");
    assertThat(gauge.value()).isEqualTo(3);
    assertThat(runtime.sql("select count(*) from public.payments").query(Long.class).single())
        .as("the number is all that the runtime role learns")
        .isZero();
  }

  /** Never 0: that would claim that nobody is waiting. */
  @Test
  void aDatabaseThatDoesNotAnswerIsNotANumber() {
    database.stop();

    assertThat(gauge.value()).isNaN();
  }

  /** A payment of a new organization, created {@code age} ago; a Pix is valid for 30 minutes. */
  private void payment(String method, String status, String age) throws SQLException {
    execute(
        """
        with organization as (
          insert into public.tenants (id, slug, name)
          select id, 'org-' || left(id::text, 13), 'Organização' from gen_random_uuid() id
          returning id
        ), person as (
          insert into public.identities (id, issuer, subject)
          select id, 'https://identity.test', id::text from organization
          returning id
        ), member as (
          insert into public.memberships (tenant_id, identity_id, role)
          select organization.id, person.id, 'OWNER' from organization, person
        )
        insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,
            amount_cents, currency, method, status, provider, provider_reference, idempotency_key,
            payload_hash, created_at, updated_at, expires_at, confirmed_at)
        select organization.id, gen_random_uuid(), person.id, 'PRO', 30, 4990, 'BRL', '%1$s',
               '%2$s', 'SIMULATED', 'SIM-' || organization.id, organization.id::text,
               repeat('0', 64), born, born,
               case when '%1$s' = 'PIX' then born + interval '30 minutes' end,
               case when '%2$s' = 'CONFIRMED' then born end
          from organization, person, (select now() - interval '%3$s' as born) moment
        """
            .formatted(method, status, age));
  }

  private void execute(String sql) throws SQLException {
    try (Connection admin = database.connectAsSuperuser();
        Statement statement = admin.createStatement()) {
      assertThat(statement.executeUpdate(sql)).isEqualTo(1);
    }
  }
}
