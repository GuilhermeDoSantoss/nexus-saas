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
 * A aplicação registra sozinha que um plano terminou (PAY-06): com a rotina ligada, o evento
 * aparece sem ninguém pedir, e toda rodada é medida. Que ela vem ligada no pacote está provado em
 * {@code PlanExpirationJobTest}.
 *
 * <p>Este contexto é fechado no fim, pelo mesmo motivo do da reconciliação: a rotina dele
 * continuaria registrando os períodos que os próximos testes deixam sem registro de propósito.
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

    // Terminou antes de qualquer outro que um teste anterior tenha deixado, então a primeira rodada
    // o pega.
    ProjectQuotaScenario.paidPeriod(
        tenant, "ACTIVE", now.minus(Duration.ofDays(900)), now.minus(Duration.ofDays(870)));

    waitFor(() -> ProjectQuotaScenario.audited(tenant, "subscription.expired") == 1);
  }

  /** Com os mesmos nomes e rótulos da reconciliação, para os mesmos painéis poderem mostrá-la. */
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
