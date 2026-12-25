package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader.Reading;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The plan and usage answer (ENT-05) against the real matrix and plan rules, with a recording
 * reader: every role reads it, in a read-only transaction; the plan in force, its period, the
 * limit, the slots left and the over-limit state follow the same rules as the reservation; a
 * missing counter or baseline fails closed.
 */
class DefaultGetEntitlementSummaryUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final Instant AT = Instant.parse("2026-12-25T18:00:00Z");
  private static final PlanPeriod FREE =
      new PlanPeriod(PlanCode.FREE, false, AT.minus(Duration.ofDays(90)), null, 5);

  private final List<String> events = new ArrayList<>();
  private Optional<Reading> reading = Optional.empty();

  private final GetEntitlementSummaryUseCase get =
      new DefaultGetEntitlementSummaryUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new TenantTransactionRunner() {
            @Override
            public <T> T execute(TenantContext context, Supplier<T> work) {
              throw new AssertionError("A read never opens a read-write transaction");
            }

            @Override
            public <T> T read(TenantContext context, Supplier<T> work) {
              events.add("read-only transaction");
              return work.get();
            }
          },
          (PlanUsageReader)
              tenant -> {
                events.add("one reading");
                return reading;
              });

  /** Decision D3: every role reads the plan and usage. */
  @ParameterizedTest
  @EnumSource(TenantRole.class)
  void everyRoleReadsThePlanInOneReading(TenantRole role) {
    reading = Optional.of(new Reading(2, List.of(FREE), AT));

    EntitlementSummary usage = get.execute(access(role));

    assertThat(events).containsExactly("read-only transaction", "one reading");
    assertThat(usage.plan()).isEqualTo(PlanCode.FREE);
    assertThat(usage.periodStartsAt()).isEmpty();
    assertThat(usage.periodEndsAt()).isEmpty();
    assertThat(usage.activeProjectLimit()).isEqualTo(5);
    assertThat(usage.slotsLeft()).isEqualTo(3);
    assertThat(usage.overLimit()).isFalse();
    assertThat(usage.asOf()).isEqualTo(AT);
  }

  /** A PRO period in force shows PRO, its dates and its limit. */
  @Test
  void aPaidPeriodInForceShowsItsDatesAndLimit() {
    Instant starts = AT.minus(Duration.ofDays(3));
    Instant ends = AT.plus(Duration.ofDays(27));
    reading =
        Optional.of(
            new Reading(
                7, List.of(FREE, new PlanPeriod(PlanCode.PRO, false, starts, ends, 50)), AT));

    EntitlementSummary usage = get.execute(access(TenantRole.VIEWER));

    assertThat(usage.plan()).isEqualTo(PlanCode.PRO);
    assertThat(usage.periodStartsAt()).contains(starts);
    assertThat(usage.periodEndsAt()).contains(ends);
    assertThat(usage.activeProjectLimit()).isEqualTo(50);
    assertThat(usage.slotsLeft()).isEqualTo(43);
  }

  /** After a PRO period ends, eight active projects are over FREE: zero slots, over the limit. */
  @Test
  void anEndedPaidPeriodLeavesTheOrganizationOverTheFreeLimit() {
    PlanPeriod ended =
        new PlanPeriod(
            PlanCode.PRO,
            false,
            AT.minus(Duration.ofDays(31)),
            AT.minus(Duration.ofSeconds(1)),
            50);
    reading = Optional.of(new Reading(8, List.of(FREE, ended), AT));

    EntitlementSummary usage = get.execute(access(TenantRole.MEMBER));

    assertThat(usage.plan()).isEqualTo(PlanCode.FREE);
    assertThat(usage.periodStartsAt()).isEmpty();
    assertThat(usage.slotsLeft()).isZero();
    assertThat(usage.overLimit()).isTrue();
  }

  /** No counter, or no FREE baseline: an internal error, never an answer without limits. */
  @Test
  void aBrokenProvisioningFailsClosed() {
    assertThatThrownBy(() -> get.execute(access(TenantRole.OWNER)))
        .isInstanceOf(IllegalStateException.class);

    reading = Optional.of(new Reading(0, List.of(), AT));
    assertThatThrownBy(() -> get.execute(access(TenantRole.OWNER)))
        .isInstanceOf(IllegalStateException.class);
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, new IdentityId(UUID.randomUUID())), role);
  }
}
