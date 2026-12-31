package com.guilhermedosantoss.nexus.payments.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.migration.DatabaseMigrations;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Os números por trás dos alertas que chamam uma pessoa por causa de pagamentos (PAY-06), lidos com
 * a role de runtime: pagamentos sem desfecho, dinheiro que não serviu ao pagamento e pagamentos
 * confirmados que o provedor passou a negar; e quantos estão em aberto. Em um banco próprio, porque
 * cada um é um número da plataforma inteira, e outros testes deixam de todos eles para trás.
 */
@Tag("integration")
class PaymentsAwaitingAttentionGaugesIntegrationTest {

  private PostgresTestDatabase database;
  private JdbcClient runtime;

  /**
   * Guardado aqui, como a aplicação guarda o bean: o registro só tem uma referência fraca a ele.
   */
  private PaymentsAwaitingAttentionGauges measured;

  private Gauge overdue;
  private Gauge untreated;
  private Gauge contradicted;
  private Gauge open;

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
    contradicted = meters.get("nexus.payments.contradictions.untreated").gauge();
    open = meters.get("nexus.payments.open").gauge();
  }

  @AfterEach
  void discardIt() {
    database.stop();
  }

  /**
   * Quinze minutos depois do prazo para um Pix, que até lá espera por quem paga, e depois da
   * criação para um cartão. Os que estão em aberto são contados desde o primeiro instante. Cada
   * pagamento é de outra organização, e a role de runtime continua sem ver nenhum deles.
   */
  @Test
  void whatHasBeenWithoutAnOutcomeForTooLongIsCounted() throws SQLException {
    assertThat(overdue.value()).isZero();
    assertThat(open.value()).isZero();

    payment("PIX", "AWAITING_PAYMENT", "44 minutes");
    payment("PIX", "PROCESSING", "44 minutes");
    payment("CREDIT_CARD", "PROCESSING", "14 minutes");
    payment("DEBIT_CARD", "CREATED", "14 minutes");
    payment("PIX", "EXPIRED", "10 days");
    payment("CREDIT_CARD", "DECLINED", "10 days");
    payment("CREDIT_CARD", "CONFIRMED", "10 days");
    assertThat(overdue.value()).as("still on time, or over").isZero();
    assertThat(open.value()).as("the four that have no outcome").isEqualTo(4);

    payment("PIX", "AWAITING_PAYMENT", "46 minutes");
    payment("PIX", "PROCESSING", "46 minutes");
    payment("CREDIT_CARD", "PROCESSING", "16 minutes");
    payment("DEBIT_CARD", "CREATED", "16 minutes");
    assertThat(overdue.value()).isEqualTo(4);

    execute(
        "update public.payments set status = 'DECLINED' where method = 'CREDIT_CARD'"
            + " and status = 'PROCESSING' and created_at < now() - interval '15 minutes'");
    assertThat(overdue.value()).isEqualTo(3);
    assertThat(open.value()).isEqualTo(7);
    assertThat(untreated.value()).as("nothing arrived that did not fit").isZero();
    assertThat(runtime.sql("select count(*) from public.payments").query(Long.class).single())
        .as("the number is all that the runtime role learns")
        .isZero();
  }

  /**
   * Seja qual for o destino do pagamento. Só o registro do que foi feito tira o dinheiro da conta.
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

    anOperator();
    execute(
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, divergence_id,"
            + " outcome, operator_id, reference, treated_at) select d.tenant_id, gen_random_uuid(),"
            + " d.payment_id, 'DIVERGENCE', d.id, 'MONEY_RETURNED', o.id, 'PAG-TEST-0001', now()"
            + " from public.payment_divergences d, public.platform_operators o"
            + " where d.reason = 'LATE_PAYMENT'");
    // Outro ato sobre o pagamento da outra, que não diz nada sobre aquele dinheiro.
    execute(
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, operator_id,"
            + " reference, treated_at) select d.tenant_id, gen_random_uuid(), d.payment_id,"
            + " 'REFUND', o.id, 'PAG-TEST-0002', now()"
            + " from public.payment_divergences d, public.platform_operators o"
            + " where d.reason = 'ANOTHER_CHARGE'");
    assertThat(untreated.value()).isEqualTo(1);
  }

  /**
   * O que uma pessoa apurou encerra a contradição que ela viu, e a saída do dinheiro encerra
   * qualquer uma. O tratamento de uma divergência do mesmo pagamento não diz nada sobre ela.
   */
  @Test
  void aDeniedPaymentIsCountedUntilSomebodySaysWhatHappened() throws SQLException {
    payment("PIX", "CONFIRMED", "10 days");
    payment("CREDIT_CARD", "CONFIRMED", "10 days");
    payment("DEBIT_CARD", "CONFIRMED", "10 days");
    assertThat(contradicted.value()).isZero();
    for (String method : List.of("PIX", "CREDIT_CARD", "DEBIT_CARD")) {
      execute(
          "insert into public.payment_contradictions (tenant_id, id, payment_id, answer)"
              + " select tenant_id, gen_random_uuid(), id, 'CANCELED' from public.payments"
              + " where method = '"
              + method
              + "'");
    }
    assertThat(contradicted.value()).isEqualTo(3);
    assertThat(untreated.value()).as("no money arrived").isZero();
    assertThat(overdue.value()).as("all of them have an outcome").isZero();
    assertThat(open.value()).isZero();

    anOperator();
    treatment("PIX", "STILL_PAID", "c.id");
    assertThat(contradicted.value()).isEqualTo(2);
    treatment("CREDIT_CARD", "CHARGEBACK", "null");
    assertThat(contradicted.value()).isEqualTo(1);
    treatment("DEBIT_CARD", "CHARGE_LOCATED", "null");
    assertThat(contradicted.value()).as("says nothing about the money leaving").isEqualTo(1);
    treatment("DEBIT_CARD", "REFUND", "null");
    assertThat(contradicted.value()).isZero();

    execute(
        "insert into public.payment_contradictions (tenant_id, id, payment_id, answer)"
            + " select tenant_id, gen_random_uuid(), id, 'DECLINED' from public.payments"
            + " where method = 'PIX'");
    assertThat(contradicted.value()).as("what was found out was about the first").isEqualTo(1);
  }

  /** Nunca 0: isso afirmaria que ninguém está esperando. */
  @Test
  void aDatabaseThatDoesNotAnswerIsNotANumber() {
    database.stop();

    assertThat(overdue.value()).isNaN();
    assertThat(untreated.value()).isNaN();
    assertThat(contradicted.value()).isNaN();
    assertThat(open.value()).isNaN();
  }

  private void anOperator() throws SQLException {
    execute(
        "insert into public.platform_operators (id, handle, db_login)"
            + " values (gen_random_uuid(), 'operator-of-payments', 'op_payments')");
  }

  /** O que alguém registrou sobre o pagamento contradito feito com {@code method}. */
  private void treatment(String method, String kind, String contradiction) throws SQLException {
    execute(
        "insert into public.payment_treatments (tenant_id, id, payment_id, kind, contradiction_id,"
            + " provider_reference, operator_id, reference, treated_at)"
            + " select c.tenant_id, gen_random_uuid(), c.payment_id, '%1$s', %2$s,"
                .formatted(kind, contradiction)
            + " case when '%1$s' = 'CHARGE_LOCATED' then 'CHARGE-1' end, o.id, 'PAG-TEST-0003',"
                .formatted(kind)
            + " now() from public.payment_contradictions c"
            + " join public.payments p on p.tenant_id = c.tenant_id and p.id = c.payment_id,"
            + " public.platform_operators o where p.method = '%s'".formatted(method));
  }

  /** Um pagamento de uma organização nova, criado {@code age} atrás; um Pix vale por 30 minutos. */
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
