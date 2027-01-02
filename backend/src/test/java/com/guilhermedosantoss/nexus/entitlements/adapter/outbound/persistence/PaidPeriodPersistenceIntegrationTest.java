package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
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
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O período PRO no PostgreSQL, como a role de runtime (PAY-04): o que o banco garante sobre ele,
 * faça a aplicação o que fizer. Ele pertence a um pagamento da mesma organização, nenhum pagamento
 * tem dois, e ele sempre termina. Que o pagamento está confirmado é garantido pelo caso de uso e
 * provado em {@code PaymentConfirmationIntegrationTest}.
 */
@IntegrationTest
class PaidPeriodPersistenceIntegrationTest {

  private static final Instant STARTS_AT = Instant.parse("2026-12-29T14:30:00.123456Z");
  private static final Instant ENDS_AT = Instant.parse("2027-01-28T14:30:00.123456Z");

  @Autowired private SubscriptionRepository subscriptions;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private JdbcClient runtime;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;

  private TenantAccessScenario scenario;
  private TenantId a;
  private UUID payment;

  @BeforeEach
  void anOrganizationThatPaid() throws SQLException {
    scenario = new TenantAccessScenario(organizations, memberships, transactions);
    a = organization("Período pago");
    payment = PaymentFixture.confirmed(a, STARTS_AT);
  }

  /** Os dois instantes até o microssegundo, e sem suspensão. */
  @Test
  void thePeriodIsStoredAsItWasBought() throws SQLException {
    start(a, payment);

    assertThat(
            PaymentFixture.texts(
                "select concat_ws(' ', plan_code, status, starts_at at time zone 'UTC',"
                    + " ends_at at time zone 'UTC', payment_id)"
                    + " from public.subscriptions where tenant_id = ?",
                a.value()))
        .containsExactly(
            "PRO ACTIVE 2026-12-29 14:30:00.123456 2027-01-28 14:30:00.123456 " + payment);
  }

  /** Aconteça o que acontecer com os locks da aplicação, isto é recusado aqui. */
  @Test
  void onePaymentNeverHasTwoPeriods() throws SQLException {
    start(a, payment);

    assertThat(constraintBrokenBy(() -> start(a, payment)))
        .isEqualTo("subscriptions_one_period_per_payment");

    assertThat(periods(a)).hasSize(1);
  }

  /**
   * O dinheiro de outra organização não explica nada aqui, mesmo que o identificador dele seja
   * conhecido.
   */
  @Test
  void aPeriodIsNeverPaidByAnotherOrganization() throws SQLException {
    TenantId b = organization("Outra que pagou");
    UUID ofB = PaymentFixture.confirmed(b, STARTS_AT);

    assertThat(constraintBrokenBy(() -> start(a, ofB))).isEqualTo("subscriptions_payment_fkey");
    assertThat(constraintBrokenBy(() -> start(a, UUID.randomUUID())))
        .isEqualTo("subscriptions_payment_fkey");

    assertThat(periods(a)).isEmpty();
    assertThat(periods(b)).isEmpty();
  }

  /** Recusado à role de runtime por uma regra da tabela, e não só pelo código que a grava. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "'PRO',  now(), now() + interval '30 days', null     | subscriptions_paid_plan_has_payment",
        "'FREE', now(), null,                       :payment | subscriptions_paid_plan_has_payment",
        "'PRO',  now(), null,                       :payment | subscriptions_paid_period_has_end",
        "'PRO',  now(), now(),                      :payment | subscriptions_period_valid"
      },
      quoteCharacter = '"')
  void aPeriodWithoutItsPaymentOrItsEndIsRefused(String values, String constraint)
      throws SQLException {
    assertThat(
            constraintBrokenBy(() ->
                transactions.run(
                    context(a),
                    () ->
                        runtime
                            .sql(
                                "insert into public.subscriptions"
                                    + " (tenant_id, id, plan_code, starts_at, ends_at, payment_id)"
                                    + " values (:tenant, gen_random_uuid(), "
                                    + values.replace(":payment", "'" + payment + "'")
                                    + ")")
                            .param("tenant", a.value())
                            .update())))
        .isEqualTo(constraint);

    assertThat(periods(a)).isEmpty();
  }

  /** A política recusa a linha de outra organização, e o repositório nem tenta. */
  @Test
  void aPeriodIsWrittenOnlyInTheTransactionOfItsOrganization() throws SQLException {
    TenantId b = organization("Outra organização");

    assertThatThrownBy(() ->
            subscriptions.startPaidPeriod(
                a, UUID.randomUUID(), PlanCode.PRO, payment, STARTS_AT, ENDS_AT))
        .isInstanceOf(TenantTransactionViolationException.class);
    assertThatThrownBy(() ->
            transactions.run(
                context(b),
                () ->
                    subscriptions.startPaidPeriod(
                        a, UUID.randomUUID(), PlanCode.PRO, payment, STARTS_AT, ENDS_AT)))
        .isInstanceOf(TenantTransactionViolationException.class);

    assertThat(periods(a)).isEmpty();
  }

  private void start(TenantId tenant, UUID paidBy) {
    transactions.run(
        context(tenant),
        () ->
            subscriptions.startPaidPeriod(
                tenant, UUID.randomUUID(), PlanCode.PRO, paidBy, STARTS_AT, ENDS_AT));
  }

  private TenantId organization(String label) {
    TenantId tenant = scenario.organization(label);
    IdentityId owner =
        identities
            .register(
                new ExternalIdentity(TestIdentityProvider.ISSUER, "periodo-" + UUID.randomUUID()))
            .identityId();
    scenario.grant(tenant, owner, MembershipRole.OWNER);
    return tenant;
  }

  private static TenantContext context(TenantId tenant) {
    return new TenantContext(tenant, new IdentityId(UUID.randomUUID()));
  }

  private static List<String> periods(TenantId tenant) throws SQLException {
    return PaymentFixture.texts(
        "select plan_code from public.subscriptions where tenant_id = ?", tenant.value());
  }

  /** A regra do banco que recusou {@code work}. */
  private static String constraintBrokenBy(Runnable work) {
    Throwable failure = catchThrowable(work::run);
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (cause instanceof PSQLException refused && refused.getServerErrorMessage() != null) {
        return refused.getServerErrorMessage().getConstraint();
      }
    }
    return "none, in " + failure;
  }
}
