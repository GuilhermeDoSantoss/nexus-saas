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
 * The numbers behind the alerts that call a person about payments (PAY-06), read as the runtime
 * role: payments without an outcome, and money that did not fit its payment. On a database of its
 * own, because each is one number for the whole platform and other tests leave both behind.
 */
@Tag("integration")
class PaymentsAwaitingAttentionGaugesIntegrationTest {

  private PostgresTestDatabase database;
  private JdbcClient runtime;

  /** Held here, as the application holds its bean: the registry only has a weak reference to it. */
  private PaymentsAwaitingAttentionGauges measured;

  private Gauge overdue;
  private Gauge untreated;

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
    measured = new PaymentsAwaitingAttentionGauges(runtime);
    measured.bindTo(meters);
    overdue = meters.get("nexus.payments.overdue").gauge();
    untreated = meters.get("nexus.payments.divergences.untreated").gauge();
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
    assertThat(overdue.value()).isZero();

    payment("PIX", "AWAITING_PAYMENT", "44 minutes");
    payment("PIX", "PROCESSING", "44 minutes");
    payment("CREDIT_CARD", "PROCESSING", "14 minutes");
    payment("DEBIT_CARD", "CREATED", "14 minutes");
    payment("PIX", "EXPIRED", "10 days");
    payment("CREDIT_CARD", "DECLINED", "10 days");
    payment("CREDIT_CARD", "CONFIRMED", "10 days");
    assertThat(overdue.value()).as("still on time, or over").isZero();

    payment("PIX", "AWAITING_PAYMENT", "46 minutes");
    payment("PIX", "PROCESSING", "46 minutes");
    payment("CREDIT_CARD", "PROCESSING", "16 minutes");
    payment("DEBIT_CARD", "CREATED", "16 minutes");
    assertThat(overdue.value()).isEqualTo(4);

    execute(
        "update public.payments set status = 'DECLINED' where method = 'CREDIT_CARD'"
            + " and status = 'PROCESSING' and created_at < now() - interval '15 minutes'");
    assertThat(overdue.value()).isEqualTo(3);
    assertThat(untreated.value()).as("nothing arrived that did not fit").isZero();
    assertThat(runtime.sql("select count(*) from public.payments").query(Long.class).single())
        .as("the number is all that the runtime role learns")
        .isZero();
  }

  /**
   * Whatever became of the payment. Only a record of what was done takes the money off the count.
   */
  @Test
  void moneyThatDidNotFitIsCountedUntilSomebodyTreatsIt() throws SQLException {
    payment("PIX", "CANCELED", "10 days");
    payment("CREDIT_CARD", "CONFIRMED", "10 days");
    assertThat(untreated.value()).isZero();

    execute(
        "insert into public.payment_divergences (tenant_id, id, payment_id, provider_reference,"
            + " amount_cents, currency, reason) select tenant_id, gen_random_uuid(), id,"
            + " 'SIM-LATE', 4990, 'BRL', 'LATE_PAYMENT' from public.payments"
            + " where status = 'CANCELED'");
    execute(
        "insert into public.payment_divergences (tenant_id, id, payment_id, provider_reference,"
            + " amount_cents, currency, reason) select tenant_id, gen_random_uuid(), id,"
            + " 'SIM-SECOND', 4990, 'BRL', 'ANOTHER_CHARGE' from public.payments"
            + " where status = 'CONFIRMED'");
    assertThat(untreated.value()).isEqualTo(2);
    assertThat(overdue.value()).as("both payments had an outcome").isZero();

    execute(
        "insert into public.platform_operators (id, handle, db_login)"
            + " values (gen_random_uuid(), 'operator-of-payments', 'op_payments')");
    execute(
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, divergence_id,"
            + " outcome, operator_id, reference, treated_at) select d.tenant_id, gen_random_uuid(),"
            + " d.payment_id, 'DIVERGENCE', d.id, 'MONEY_RETURNED', o.id, 'PAG-TEST-0001', now()"
            + " from public.payment_divergences d, public.platform_operators o"
            + " where d.reason = 'LATE_PAYMENT'");
    // Another act about the payment of the other one, which says nothing about that money.
    execute(
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, operator_id,"
            + " reference, treated_at) select d.tenant_id, gen_random_uuid(), d.payment_id,"
            + " 'REFUND', o.id, 'PAG-TEST-0002', now()"
            + " from public.payment_divergences d, public.platform_operators o"
            + " where d.reason = 'ANOTHER_CHARGE'");
    assertThat(untreated.value()).isEqualTo(1);
  }

  /** Never 0: that would claim that nobody is waiting. */
  @Test
  void aDatabaseThatDoesNotAnswerIsNotANumber() {
    database.stop();

    assertThat(overdue.value()).isNaN();
    assertThat(untreated.value()).isNaN();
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
