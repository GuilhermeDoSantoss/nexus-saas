package com.guilhermedosantoss.nexus.entitlements.domain.quota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The quota decision of ENT-02: which plan is in force (GOV-15) and whether one more active project
 * fits. Limits here are the test's own numbers, not the catalog's: the catalog is checked against
 * the database elsewhere ({@code PlanCatalogIntegrationTest}).
 */
class ProjectQuotaRulesTest {

  private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");
  private static final PlanPeriod FREE =
      new PlanPeriod(PlanCode.FREE, false, NOW.minus(Duration.ofDays(30)), null, 5);

  private static PlanPeriod pro(Instant starts, Instant ends, boolean suspended) {
    return new PlanPeriod(PlanCode.PRO, suspended, starts, ends, 50);
  }

  @Test
  void withoutAPaidPeriodTheFreeBaselineIsInForce() {
    assertThat(EffectivePlan.at(List.of(FREE), NOW)).isEqualTo(FREE);
  }

  @Test
  void aPaidPeriodCoveringNowWins() {
    PlanPeriod pro = pro(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)), false);
    assertThat(EffectivePlan.at(List.of(FREE, pro), NOW)).isEqualTo(pro);
  }

  @Test
  void aPaidPeriodIsInForceFromItsFirstInstantAndNotAtItsEnd() {
    PlanPeriod pro = pro(NOW, NOW.plus(Duration.ofDays(30)), false);
    assertThat(EffectivePlan.at(List.of(FREE, pro), NOW)).isEqualTo(pro);
    PlanPeriod ended = pro(NOW.minus(Duration.ofDays(30)), NOW, false);
    assertThat(EffectivePlan.at(List.of(FREE, ended), NOW)).isEqualTo(FREE);
  }

  @Test
  void anExpiredFutureOrSuspendedPaidPeriodLeavesFree() {
    List<PlanPeriod> periods =
        List.of(
            FREE,
            pro(NOW.minus(Duration.ofDays(60)), NOW.minus(Duration.ofDays(30)), false),
            pro(NOW.plus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(31)), false),
            pro(NOW.minus(Duration.ofDays(1)), NOW.plus(Duration.ofDays(29)), true));
    assertThat(EffectivePlan.at(periods, NOW)).isEqualTo(FREE);
  }

  @Test
  void ofOverlappingPaidPeriodsTheOneThatStartedLastWins() {
    PlanPeriod older = pro(NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(20)), false);
    PlanPeriod newer = pro(NOW.minus(Duration.ofDays(2)), NOW.plus(Duration.ofDays(28)), false);
    assertThat(EffectivePlan.at(List.of(newer, FREE, older), NOW)).isEqualTo(newer);
  }

  @Test
  void anOrganizationWithoutItsFreeBaselineFailsClosed() {
    assertThatThrownBy(() -> EffectivePlan.at(List.of(), NOW))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void oneMoreFitsBelowTheLimitAndNotAtOrAboveIt() {
    assertThatCode(() -> new ProjectQuota(0, 5).requireRoomForOneMore()).doesNotThrowAnyException();
    assertThatCode(() -> new ProjectQuota(4, 5).requireRoomForOneMore()).doesNotThrowAnyException();
    assertThatThrownBy(() -> new ProjectQuota(5, 5).requireRoomForOneMore())
        .isInstanceOfSatisfying(
            ProjectQuotaExceededException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ProjectQuotaExceededException.CODE);
              assertThat(refused.category()).isEqualTo(ErrorCategory.CONFLICT);
            });
    // A PRO period that ended with 12 active projects leaves the organization above FREE's 5.
    assertThatThrownBy(() -> new ProjectQuota(12, 5).requireRoomForOneMore())
        .isInstanceOf(ProjectQuotaExceededException.class);
  }

  /**
   * ENT-04, ADR-012: over the limit means more active projects than the plan allows, never at the
   * limit; slots left never go negative, so an organization above FREE after a PRO period shows
   * zero, not a debt.
   */
  @Test
  void overTheLimitIsStrictlyAboveItAndSlotsLeftNeverGoNegative() {
    assertThat(new ProjectQuota(4, 5).isOverLimit()).isFalse();
    assertThat(new ProjectQuota(5, 5).isOverLimit()).isFalse();
    assertThat(new ProjectQuota(12, 5).isOverLimit()).isTrue();
    assertThat(new ProjectQuota(3, 5).slotsLeft()).isEqualTo(2);
    assertThat(new ProjectQuota(5, 5).slotsLeft()).isZero();
    assertThat(new ProjectQuota(12, 5).slotsLeft()).isZero();
  }

  @Test
  void impossibleCountsAndLimitsAreRefused() {
    assertThatThrownBy(() -> new ProjectQuota(-1, 5)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ProjectQuota(0, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new PlanPeriod(PlanCode.PRO, false, NOW, NOW, 50))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
