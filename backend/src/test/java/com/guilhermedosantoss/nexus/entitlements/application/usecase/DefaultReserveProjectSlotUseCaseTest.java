package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuotaExceededException;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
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
 * The reservation of ENT-02 over a recording store: lock first, decide with the plan in force at
 * the database's time of the transaction, advance only when there is room, and fail closed on a
 * broken provisioning. The lock itself is proven against PostgreSQL in the integration tests.
 */
class DefaultReserveProjectSlotUseCaseTest {

  private static final TenantContext CONTEXT =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private static final Instant DATABASE_NOW = Instant.parse("2026-12-24T10:00:00Z");
  private static final PlanPeriod FREE =
      new PlanPeriod(PlanCode.FREE, false, DATABASE_NOW.minus(Duration.ofDays(90)), null, 5);

  private final List<String> events = new ArrayList<>();
  private Optional<Integer> counter = Optional.of(0);
  private List<PlanPeriod> periods = List.of(FREE);

  private final ReserveProjectSlotUseCase reserve =
      new DefaultReserveProjectSlotUseCase(new RecordingQuota());

  @Test
  void belowTheLimitTheCounterAdvancesOnceAfterTheLock() {
    counter = Optional.of(4);

    reserve.execute(CONTEXT);

    assertThat(events).containsExactly("lock usage", "read periods", "add one");
  }

  @Test
  void atTheLimitNothingAdvances() {
    counter = Optional.of(5);

    assertThatThrownBy(() -> reserve.execute(CONTEXT))
        .isInstanceOf(ProjectQuotaExceededException.class);
    assertThat(events).containsExactly("lock usage", "read periods");
  }

  @Test
  void aPaidPeriodInForceRaisesTheLimit() {
    counter = Optional.of(49);
    periods =
        List.of(
            FREE,
            new PlanPeriod(
                PlanCode.PRO,
                false,
                DATABASE_NOW.minus(Duration.ofDays(1)),
                DATABASE_NOW.plus(Duration.ofDays(29)),
                50));

    reserve.execute(CONTEXT);

    assertThat(events).contains("add one");
  }

  /** The plan is decided at the database's time, not the application's clock. */
  @Test
  void aPaidPeriodThatEndedBeforeTheTransactionLeavesFree() {
    counter = Optional.of(5);
    periods =
        List.of(
            FREE,
            new PlanPeriod(
                PlanCode.PRO,
                false,
                DATABASE_NOW.minus(Duration.ofDays(30)),
                DATABASE_NOW.minusSeconds(1),
                50));

    assertThatThrownBy(() -> reserve.execute(CONTEXT))
        .isInstanceOf(ProjectQuotaExceededException.class);
  }

  @Test
  void aMissingCounterOrBaselineFailsClosedWithoutAdvancing() {
    counter = Optional.empty();
    assertThatThrownBy(() -> reserve.execute(CONTEXT)).isInstanceOf(IllegalStateException.class);

    counter = Optional.of(0);
    periods = List.of();
    assertThatThrownBy(() -> reserve.execute(CONTEXT)).isInstanceOf(IllegalStateException.class);
    assertThat(events).doesNotContain("add one");
  }

  private final class RecordingQuota implements ProjectQuotaRepository {

    @Override
    public Optional<LockedUsage> lockUsage(TenantId tenantId) {
      assertThat(tenantId).isEqualTo(CONTEXT.tenantId());
      events.add("lock usage");
      return counter.map(count -> new LockedUsage(count, DATABASE_NOW));
    }

    @Override
    public List<PlanPeriod> planPeriods(TenantId tenantId) {
      events.add("read periods");
      return periods;
    }

    @Override
    public void addActiveProject(TenantId tenantId) {
      events.add("add one");
    }

    @Override
    public boolean removeActiveProject(TenantId tenantId) {
      throw new AssertionError("A reservation never releases a slot");
    }
  }
}
