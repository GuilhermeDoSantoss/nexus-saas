package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PaidTerms;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The two questions that a purchase asks about plans (PAY-03): how much PRO costs, with the plan
 * state locked, and whether a paid period is in force. The lock is proven against PostgreSQL in
 * {@code PaymentCreationIntegrationTest}.
 */
class ProPlanPurchaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final Instant NOW = Instant.parse("2026-12-29T14:30:00Z");
  private static final PlanPeriod FREE =
      new PlanPeriod(PlanCode.FREE, false, NOW.minus(Duration.ofDays(90)), null, 5);

  private final List<String> events = new ArrayList<>();
  private Optional<Integer> counter = Optional.of(3);
  private Optional<Plan> pro =
      Optional.of(new Plan(PlanCode.PRO, 50, Optional.of(new PaidTerms(Money.brl(4990), 30))));
  private Optional<PlanUsageReader.Reading> reading = Optional.empty();

  private final LockProPlanOfferUseCase offer =
      new DefaultLockProPlanOfferUseCase(
          new LockOnlyQuota(),
          code -> {
            events.add("read " + code);
            return pro;
          });
  private final IsPaidPlanInForceUseCase paidPlanInForce =
      new DefaultIsPaidPlanInForceUseCase(tenant -> reading);

  /** The instant is the one read after the lock, so a wait does not shorten a deadline. */
  @Test
  void theOfferIsTheCatalogsReadUnderTheLock() {
    PlanOffer read = offer.execute(CONTEXT);

    assertThat(read).isEqualTo(new PlanOffer(Money.brl(4990), 30, NOW));
    assertThat(events).containsExactly("lock usage", "read PRO");
  }

  /** Never sold for nothing, and never without the lock that orders the purchases. */
  @Test
  void whatIsMissingStopsThePurchase() {
    pro = Optional.of(new Plan(PlanCode.PRO, 50, Optional.empty()));
    assertThatThrownBy(() -> offer.execute(CONTEXT)).isInstanceOf(IllegalStateException.class);

    pro = Optional.empty();
    assertThatThrownBy(() -> offer.execute(CONTEXT)).isInstanceOf(IllegalStateException.class);

    counter = Optional.empty();
    assertThatThrownBy(() -> offer.execute(CONTEXT)).isInstanceOf(IllegalStateException.class);
  }

  /** From its first instant until just before its end: at the end, the organization buys again. */
  @Test
  void aPaidPeriodIsInForceFromItsStartUntilItsEnd() {
    assertThat(inForceWith(FREE)).isFalse();
    assertThat(inForceWith(FREE, pro(NOW, NOW.plusSeconds(1)))).isTrue();
    assertThat(inForceWith(FREE, pro(NOW.minusSeconds(1), NOW))).isFalse();
    assertThat(inForceWith(FREE, pro(NOW.plusSeconds(1), NOW.plusSeconds(2)))).isFalse();
  }

  @Test
  void anOrganizationWithoutACounterAnswersNothing() {
    assertThatThrownBy(() -> paidPlanInForce.execute(CONTEXT))
        .isInstanceOf(IllegalStateException.class);
  }

  private boolean inForceWith(PlanPeriod... periods) {
    reading = Optional.of(new PlanUsageReader.Reading(0, List.of(periods), NOW));
    return paidPlanInForce.execute(CONTEXT);
  }

  private static PlanPeriod pro(Instant startsAt, Instant endsAt) {
    return new PlanPeriod(PlanCode.PRO, false, startsAt, endsAt, 50);
  }

  /** A purchase locks the counter and leaves the projects alone. */
  private final class LockOnlyQuota implements ProjectQuotaRepository {

    @Override
    public Optional<LockedUsage> lockUsage(TenantId tenantId) {
      assertThat(tenantId).isEqualTo(CONTEXT.tenantId());
      events.add("lock usage");
      return counter.map(count -> new LockedUsage(count, NOW));
    }

    @Override
    public List<PlanPeriod> planPeriods(TenantId tenantId) {
      throw new AssertionError("The offer does not read periods");
    }

    @Override
    public void addActiveProject(TenantId tenantId) {
      throw new AssertionError("A purchase does not take a slot");
    }

    @Override
    public boolean removeActiveProject(TenantId tenantId) {
      throw new AssertionError("A purchase does not release a slot");
    }
  }
}
