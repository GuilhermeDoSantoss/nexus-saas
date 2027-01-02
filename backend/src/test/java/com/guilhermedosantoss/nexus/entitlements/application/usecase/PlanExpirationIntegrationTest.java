package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.AuditTrailFault;
import com.guilhermedosantoss.nexus.testsupport.Concurrently;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O fim de um período pago na trilha de auditoria, no PostgreSQL e como a role de runtime (PAY-06,
 * ADR-012, decisão D2): gravado uma vez, tente quem tentar e quantas vezes for, só para o que de
 * fato terminou, e nunca sem o evento dele. Que o plano muda no instante exato sem nada disto está
 * provado em {@code PlanValidityIntegrationTest}, onde nenhuma rotina roda.
 *
 * <p>A consulta responde sobre a plataforma inteira, e o banco é compartilhado com as outras
 * classes de teste: cada teste começa sem nada por registrar, para o que for encontrado ser dele.
 */
@IntegrationTest
class PlanExpirationIntegrationTest {

  private static final String EXPIRED = "subscription.expired SYSTEM ";

  @Autowired private RecordPlanExpirationUseCase recordPlanExpiration;
  @Autowired private RecordEndedPeriodsUseCase recordEndedPeriods;
  @Autowired private PlanExpirationRecords records;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantId a;
  private Instant now;

  @BeforeEach
  void anOrganizationOnFreeAndNothingLeftToRecord() throws SQLException {
    PaymentFixture.texts(
        "update public.subscriptions set expiration_recorded_at = clock_timestamp()"
            + " where status = 'ACTIVE' and ends_at <= clock_timestamp()"
            + " and expiration_recorded_at is null returning id");
    a = organization("Fim do plano");
    now = Instant.now();
  }

  // ------------------------------------------------------------------------------- o que é gravado

  /** Pela plataforma, sobre o período, um instante depois do fim, e só na primeira vez. */
  @Test
  void aPeriodThatEndedIsRecordedOnce() throws SQLException {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    recordPlanExpiration.execute(a);
    recordPlanExpiration.execute(a);

    assertThat(trail(a)).containsExactly(EXPIRED + period);
    assertThat(recorded(period)).isTrue();
  }

  /**
   * O que encontra uma aplicação que ficou muito tempo parada: cada período tem o próprio evento.
   */
  @Test
  void everyPeriodThatEndedIsRecorded() throws SQLException {
    UUID first =
        period(a, "ACTIVE", now.minus(Duration.ofDays(90)), now.minus(Duration.ofDays(60)));
    UUID second =
        period(a, "ACTIVE", now.minus(Duration.ofDays(50)), now.minus(Duration.ofDays(20)));

    recordPlanExpiration.execute(a);

    assertThat(trail(a)).containsExactlyInAnyOrder(EXPIRED + first, EXPIRED + second);
  }

  /** Nada terminou: nem o período em vigor, nem o próximo, nem o FREE, que nunca termina. */
  @Test
  void whatDidNotEndIsNotRecorded() throws SQLException {
    period(a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));
    period(a, "ACTIVE", now.plus(Duration.ofDays(40)), now.plus(Duration.ofDays(70)));

    recordPlanExpiration.execute(a);

    assertThat(trail(a)).isEmpty();
    assertThat(found()).isEmpty();
  }

  /**
   * O relógio é lido quando o registro é feito, e não quando a transação começou: uma compra que
   * esperou a vez até depois do fim o deixaria de fora.
   */
  @Test
  void aPeriodThatEndsWhileTheTransactionIsOpenIsRecorded() throws SQLException {
    OffsetDateTime end = now.plusSeconds(1).atOffset(ZoneOffset.UTC);
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), end.toInstant());

    TenantContext context = context(a);
    transactions.run(
        context,
        () -> {
          assertThat(
                  runtime
                      .sql("select now() < :end from pg_sleep_until(:end)")
                      .param("end", end)
                      .query(Boolean.class)
                      .single())
              .as("the transaction began before the end")
              .isTrue();
          recordEndedPeriods.execute(context);
        });

    assertThat(trail(a)).containsExactly(EXPIRED + period);
  }

  /** O fim dele foi registrado quando foi interrompido, e ele só tem um. */
  @Test
  void anInterruptedPeriodDoesNotEndAgain() throws SQLException {
    period(a, "SUSPENDED", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    recordPlanExpiration.execute(a);

    assertThat(trail(a)).isEmpty();
    assertThat(found()).isEmpty();
  }

  /** A suspensão para as pessoas, e não o relógio do que elas contrataram (GOV-14). */
  @Test
  void thePeriodOfASuspendedOrganizationIsRecordedToo() throws SQLException {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));
    TenantAccessScenario.suspend(a);

    assertThat(found()).containsExactly(a);
    recordPlanExpiration.execute(a);

    assertThat(trail(a)).contains(EXPIRED + period);
  }

  // --------------------------------------------------------------------------- uma vez, ou nenhuma

  /** Várias instâncias encontram o mesmo período: uma delas grava o fim dele. */
  @Test
  void simultaneousRoundsRecordOneEvent() throws Exception {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    Concurrently.simultaneously(
        8,
        index -> {
          recordPlanExpiration.execute(a);
          return null;
        });

    assertThat(trail(a)).containsExactly(EXPIRED + period);
  }

  /**
   * A mais estreita dessas corridas, passo a passo: esta já está esperando a linha quando a outra
   * confirma. O que ela encontra então é um período registrado, ou um que um operador acabou de
   * interromper, cujo fim já está na trilha como interrupção.
   */
  @ParameterizedTest
  @ValueSource(strings = {"expiration_recorded_at = now()", "status = 'SUSPENDED'"})
  void whoWaitedForAnotherEndWritesNothing(String change) throws Exception {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));
    ExecutorService thread = Executors.newSingleThreadExecutor();
    try (Connection other = PostgresTestDatabase.shared().connectAsSuperuser()) {
      other.setAutoCommit(false);
      hold(other, "update public.subscriptions set " + change + " where id = ?", period);
      Future<?> waiting = thread.submit(() -> recordPlanExpiration.execute(a));
      Concurrently.awaitLockWaiter("%set expiration_recorded_at = clock_timestamp()%");
      other.commit();
      Concurrently.result(waiting);
    } finally {
      thread.shutdownNow();
    }

    assertThat(trail(a)).isEmpty();
  }

  /**
   * Um período que alguém segura por tempo demais fica para a próxima rodada, como qualquer falha
   * passageira.
   */
  @Test
  void theWaitForAPeriodIsBounded() throws SQLException {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));
    try (Connection other = PostgresTestDatabase.shared().connectAsSuperuser()) {
      other.setAutoCommit(false);
      hold(other, "select 1 from public.subscriptions where id = ? for update", period);

      assertThatThrownBy(() -> recordPlanExpiration.execute(a))
          .isInstanceOf(CannotAcquireLockException.class);
    }

    recordPlanExpiration.execute(a);
    assertThat(trail(a)).containsExactly(EXPIRED + period);
  }

  /** Quem cria um projeto segura o contador, e nenhum dos dois faz o outro esperar. */
  @Test
  void theRoutineDoesNotWaitForTheQuota() throws SQLException {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));
    try (Connection creation = PostgresTestDatabase.shared().connectAsSuperuser()) {
      creation.setAutoCommit(false);
      hold(creation, "select 1 from public.usage where tenant_id = ? for update", a.value());

      recordPlanExpiration.execute(a);
    }

    assertThat(trail(a)).containsExactly(EXPIRED + period);
  }

  /**
   * Um fim marcado e fora da trilha se perderia para sempre: a próxima rodada o encontra de novo.
   */
  @Test
  void aFailureOfTheTrailLeavesThePeriodToBeRecorded() throws SQLException {
    UUID period = period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    AuditTrailFault.during(
        a,
        () -> {
          assertThatThrownBy(() -> recordPlanExpiration.execute(a))
              .hasStackTraceContaining(AuditTrailFault.MESSAGE);
          assertThat(recorded(period)).isFalse();
          assertThat(found()).containsExactly(a);
        });

    recordPlanExpiration.execute(a);
    assertThat(trail(a)).containsExactly(EXPIRED + period);
  }

  // ------------------------------------------------------------------------------- uma organização

  /** Só as linhas da organização da transação, e só dentro de uma. */
  @Test
  void anotherOrganizationIsNotTouched() throws SQLException {
    TenantId b = organization("Outra que terminou");
    period(a, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));
    UUID ofB = period(b, "ACTIVE", now.minus(Duration.ofDays(30)), now.minusSeconds(1));

    recordPlanExpiration.execute(a);
    assertThatThrownBy(() -> records.record(b))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() -> transactions.run(context(a), () -> records.record(b)))
        .isInstanceOf(TenantTransactionViolationException.class);
    // Diga o comando o que disser, o Row-Level Security só lhe mostra os períodos de A.
    transactions.run(
        context(a),
        () ->
            assertThat(
                    runtime
                        .sql(
                            "update public.subscriptions set expiration_recorded_at = now()"
                                + " where id = :period")
                        .param("period", ofB)
                        .update())
                .isZero());

    assertThat(trail(b)).isEmpty();
    assertThat(recorded(ofB)).isFalse();
    assertThat(found()).containsExactly(b);
  }

  /** O que terminou primeiro é encontrado primeiro, e nunca mais do que foi pedido. */
  @Test
  void theOrganizationsAreFoundInTheOrderThatTheirPeriodsEnded() throws SQLException {
    TenantId b = organization("Terminou antes");
    period(a, "ACTIVE", now.minus(Duration.ofDays(31)), now.minus(Duration.ofDays(1)));
    period(b, "ACTIVE", now.minus(Duration.ofDays(32)), now.minus(Duration.ofDays(2)));

    assertThat(records.organizationsToRecord(1)).containsExactly(b);
    assertThat(records.organizationsToRecord(2)).containsExactly(b, a);

    recordPlanExpiration.execute(b);
    recordPlanExpiration.execute(a);
    assertThat(found()).isEmpty();
  }

  /** O limite é da função, e não de quem a chama. */
  @Test
  void noMoreThanAHundredAreEverListed() throws SQLException {
    for (int each = 0; each < 101; each++) {
      period(a, "ACTIVE", now.minus(Duration.ofDays(60)), now.minus(Duration.ofDays(30)));
    }

    assertThat(records.organizationsToRecord(1000)).hasSize(100);
  }

  // -------------------------------------------------------------------------- o que o banco recusa

  /**
   * Uma marca anterior ao fim, ou no FREE, que não tem um, faça a aplicação o que fizer. A
   * constraint não sabe nada do relógio: que o fim já chegou é tarefa do comando que o marca.
   */
  @ParameterizedTest
  @CsvSource({"PRO, now()", "PRO, ends_at - interval '1 microsecond'", "FREE, now()"})
  void aMarkEarlierThanTheEndIsRefused(String plan, String instant) throws SQLException {
    period(a, "ACTIVE", now.minus(Duration.ofDays(1)), now.plus(Duration.ofDays(29)));

    Throwable failure =
        catchThrowable(() ->
            transactions.run(
                context(a),
                () ->
                    runtime
                        .sql(
                            "update public.subscriptions set expiration_recorded_at = "
                                + instant
                                + " where plan_code = :plan")
                        .param("plan", plan)
                        .update()));

    assertThat(constraintIn(failure)).isEqualTo("subscriptions_expiration_recorded_after_the_end");
  }

  // ------------------------------------------------------------------------------------ auxiliares

  /** Executa {@code statement} na transação aberta de {@code connection}, que segura a linha. */
  private static void hold(Connection connection, String statement, UUID row) throws SQLException {
    try (PreparedStatement holding = connection.prepareStatement(statement)) {
      holding.setObject(1, row);
      holding.execute();
    }
  }

  private List<TenantId> found() {
    return records.organizationsToRecord(100);
  }

  private TenantId organization(String label) {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantId tenant = new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree(label);
    IdentityId owner =
        identities
            .register(
                new ExternalIdentity(TestIdentityProvider.ISSUER, "vigencia-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, owner, MembershipRole.OWNER);
    return tenant;
  }

  private static UUID period(TenantId tenant, String status, Instant startsAt, Instant endsAt)
      throws SQLException {
    return ProjectQuotaScenario.paidPeriod(tenant, status, startsAt, endsAt);
  }

  private static TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  /** Os eventos sobre planos de {@code tenant}: {@code action author period}. */
  private static List<String> trail(TenantId tenant) throws SQLException {
    return PaymentFixture.texts(
        "select concat_ws(' ', action, actor_kind, resource_id) from public.audit_events"
            + " where tenant_id = ? and resource_type = 'subscription'",
        tenant.value());
  }

  /** Se o fim de {@code period} está marcado, e marcado depois de ter acontecido. */
  private static boolean recorded(UUID period) throws SQLException {
    return !PaymentFixture.texts(
            "select id from public.subscriptions where id = ? and expiration_recorded_at >= ends_at"
                + " and expiration_recorded_at <= clock_timestamp()",
            period)
        .isEmpty();
  }

  private static String constraintIn(Throwable failure) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException refused && refused.getServerErrorMessage() != null) {
        return refused.getServerErrorMessage().getConstraint();
      }
    }
    return "none, in " + failure;
  }
}
