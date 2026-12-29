package com.guilhermedosantoss.nexus.payments.adapter.inbound.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.usecase.CreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantAccessResolver;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * The application reconciles by itself (PAY-06): with the routine on, as it is packaged, a payment
 * that is due is confirmed without anybody asking, and what the alerts watch is measured.
 *
 * <p>This context is closed at the end. Kept in the cache, as the others are, its routine would go
 * on confirming the payments that the next tests leave open on purpose.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
      "nexus.payments.reconciliation.enabled=true",
      "nexus.payments.reconciliation.interval=1s"
    })
@DirtiesContext
class PaymentReconciliationJobIntegrationTest {

  private static final Duration LIMIT = Duration.ofSeconds(30);

  @Autowired private CreatePaymentUseCase create;
  @Autowired private TenantAccessResolver resolver;
  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private MeterRegistry meters;

  @Test
  void aDuePaymentIsConfirmedWithoutAnybodyAsking() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantId tenant =
        new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Rotina");
    String subject = "proprietaria-" + UUID.randomUUID();
    IdentityId owner =
        identities
            .register(new ExternalIdentity(TestIdentityProvider.ISSUER, subject))
            .identityId();
    scenario.grant(tenant, owner, MembershipRole.OWNER);
    PaymentId payment =
        create
            .execute(
                new CreatePaymentCommand(
                    resolver.resolve(
                        new AuthenticatedIdentity(owner, TestIdentityProvider.ISSUER, subject),
                        tenant),
                    "compra-" + UUID.randomUUID(),
                    PaidPlan.PRO,
                    PaymentMethod.PIX))
            .id();
    double before = activated();

    dueBeforeAnyOther(payment);

    waitFor(() -> PaymentFixture.of(tenant).equals(List.of("PIX CONFIRMED 4990 2")));
    assertThat(
            PaymentFixture.texts(
                "select payment_id from public.subscriptions where tenant_id = ? and plan_code ="
                    + " 'PRO'",
                tenant.value()))
        .containsExactly(payment.toString());
    waitFor(() -> activated() > before);
  }

  /**
   * The names and labels that the alert of the stopped reconciliation is written with ({@code
   * tasks_scheduled_execution_seconds_count}). They come from the framework: an upgrade that
   * renamed them would leave the alert silent for ever.
   */
  @Test
  void everyRoundIsMeasuredWithItsOutcome() throws SQLException {
    waitFor(() ->
        meters
            .find("tasks.scheduled.execution")
            .tag("code.namespace", PaymentReconciliationJob.class.getName())
            .tag("code.function", "round")
            .tag("outcome", "SUCCESS")
            .timers()
            .stream()
            .anyMatch(timer -> timer.count() >= 2));
  }

  private double activated() {
    return meters
        .get(PaymentReconciliationJob.CHECKS_METER)
        .tag("outcome", "activated")
        .counter()
        .count();
  }

  /** Earlier tests left payments open, and a round treats twenty. */
  private static void dueBeforeAnyOther(PaymentId payment) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "update public.payment_checks set next_check_at = timestamptz '2000-01-01 UTC'"
                    + " where payment_id = ?")) {
      statement.setObject(1, payment.value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
  }

  @FunctionalInterface
  private interface Condition {
    boolean holds() throws SQLException;
  }

  private static void waitFor(Condition condition) throws SQLException {
    long deadline = System.nanoTime() + LIMIT.toNanos();
    while (!condition.holds()) {
      assertThat(System.nanoTime()).as("nothing happened within the limit").isLessThan(deadline);
      LockSupport.parkNanos(Duration.ofMillis(100).toNanos());
    }
  }
}
