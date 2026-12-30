package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.schedule;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.application.port.MembershipRepository;
import com.guilhermedosantoss.nexus.organizations.application.port.OrganizationRepository;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.membership.MembershipRole;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProjectQuotaScenario;
import com.guilhermedosantoss.nexus.testsupport.TenantAccessScenario;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/**
 * The application records by itself that a plan ended (PAY-06): with the routine on, the event
 * appears without anybody asking, and every round is measured. That it is packaged on is proven in
 * {@code PlanExpirationJobTest}.
 *
 * <p>This context is closed at the end, for the same reason as the one of the reconciliation: its
 * routine would go on recording the periods that the next tests leave unrecorded on purpose.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
      "nexus.entitlements.expiration.enabled=true",
      "nexus.entitlements.expiration.interval=1s"
    })
@DirtiesContext
class PlanExpirationJobIntegrationTest {

  private static final Duration LIMIT = Duration.ofSeconds(30);

  @Autowired private TenantTransactionRunner transactions;
  @Autowired private StartFreePlanUseCase startFreePlan;
  @Autowired private OrganizationRepository organizations;
  @Autowired private MembershipRepository memberships;
  @Autowired private IdentityRegistry identities;
  @Autowired private MeterRegistry meters;

  @Test
  void aPlanThatEndsIsRecordedWithoutAnybodyAsking() throws SQLException {
    TenantAccessScenario scenario =
        new TenantAccessScenario(organizations, memberships, transactions);
    TenantId tenant =
        new ProjectQuotaScenario(scenario, startFreePlan).organizationOnFree("Rotina do plano");
    scenario.grant(
        tenant,
        identities
            .register(
                new ExternalIdentity(
                    TestIdentityProvider.ISSUER, "proprietaria-" + UUID.randomUUID()))
            .identityId(),
        MembershipRole.OWNER);
    Instant now = Instant.now();

    // Ended before any other that an earlier test left behind, so the first round takes it.
    ProjectQuotaScenario.paidPeriod(
        tenant, "ACTIVE", now.minus(Duration.ofDays(900)), now.minus(Duration.ofDays(870)));

    waitFor(() -> ProjectQuotaScenario.audited(tenant, "subscription.expired") == 1);
  }

  /** With the same names and labels as the reconciliation, so the same panels can show it. */
  @Test
  void everyRoundIsMeasuredWithItsOutcome() throws SQLException {
    waitFor(() ->
        meters
            .find("tasks.scheduled.execution")
            .tag("code.namespace", PlanExpirationJob.class.getName())
            .tag("code.function", "round")
            .tag("outcome", "SUCCESS")
            .timers()
            .stream()
            .anyMatch(timer -> timer.count() >= 2));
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
