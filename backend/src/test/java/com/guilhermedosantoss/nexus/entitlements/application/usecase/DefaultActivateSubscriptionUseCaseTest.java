package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The PRO period that a payment buys (PAY-04), with recording stand-ins for the repositories: how
 * long it is, when there is none, and what the trail says. The transaction, the locks and the
 * constraints are proven against PostgreSQL in {@code PaymentConfirmationIntegrationTest}.
 */
class DefaultActivateSubscriptionUseCaseTest {

  private static final Instant CONFIRMED_AT = Instant.parse("2026-12-29T14:30:00.123456Z");
  private static final Instant LONG_AGO = Instant.parse("2026-01-01T00:00:00Z");
  private static final PlanPeriod BASELINE =
      new PlanPeriod(PlanCode.FREE, false, LONG_AGO, null, 5);

  private final TenantContext context =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private final UUID payment = UUID.randomUUID();
  private final List<PlanPeriod> periods = new ArrayList<>(List.of(BASELINE));
  private final List<Started> started = new ArrayList<>();
  private final List<AuditRecord> audited = new ArrayList<>();

  private record Started(
      TenantId tenant, UUID id, PlanCode plan, UUID payment, Instant startsAt, Instant endsAt) {}

  private final ActivateSubscriptionUseCase activate =
      new DefaultActivateSubscriptionUseCase(new Periods(), new Subscriptions(), audited::add);

  /** It begins with the confirmation, to the microsecond, and lasts the days that were bought. */
  @Test
  void theFreeOrganizationGetsTheDaysThatItBought() {
    assertThat(activate.execute(command(30))).isTrue();

    assertThat(started).hasSize(1);
    Started period = started.getFirst();
    assertThat(period.tenant()).isEqualTo(context.tenantId());
    assertThat(period.plan()).isEqualTo(PlanCode.PRO);
    assertThat(period.payment()).isEqualTo(payment);
    assertThat(period.startsAt()).isEqualTo(CONFIRMED_AT);
    assertThat(period.endsAt()).isEqualTo(Instant.parse("2027-01-28T14:30:00.123456Z"));
  }

  /** The days come from the payment, whatever the catalog says today. */
  @Test
  void anotherNumberOfDaysIsAnotherEnd() {
    activate.execute(command(7));

    assertThat(started.getFirst().endsAt()).isEqualTo(Instant.parse("2027-01-05T14:30:00.123456Z"));
  }

  /** Everybody who reads the trail sees this event, so it has the period and not the payment. */
  @Test
  void theTrailNamesThePlatformAndThePeriodAndNeverThePayment() {
    activate.execute(command(30));

    assertThat(audited).hasSize(1);
    AuditRecord event = audited.getFirst();
    assertThat(event.action()).isEqualTo(AuditAction.SUBSCRIPTION_ACTIVATED);
    assertThat(event.action().financial()).isFalse();
    assertThat(event.bySystem()).isTrue();
    assertThat(event.context()).isEqualTo(context);
    assertThat(event.resourceId())
        .isEqualTo(started.getFirst().id().toString())
        .isNotEqualTo(payment.toString());
  }

  @Test
  void aPeriodInForceIsNeitherExtendedNorFollowedByAnother() {
    periods.add(paid(false, CONFIRMED_AT.minusSeconds(60), CONFIRMED_AT.plusNanos(1000)));

    assertThat(activate.execute(command(30))).isFalse();

    assertThat(started).isEmpty();
    assertThat(audited).isEmpty();
  }

  /**
   * The end is the first instant that the period does not cover: there the organization is FREE.
   */
  @Test
  void aPeriodThatEndedAtTheVeryInstantIsNotInTheWay() {
    periods.add(paid(false, CONFIRMED_AT.minusSeconds(60), CONFIRMED_AT));

    assertThat(activate.execute(command(30))).isTrue();
  }

  /** What was withdrawn after a reversal does not keep the organization from buying again. */
  @Test
  void aSuspendedPeriodIsNotInTheWay() {
    periods.add(paid(true, CONFIRMED_AT.minusSeconds(60), CONFIRMED_AT.plusSeconds(60)));

    assertThat(activate.execute(command(30))).isTrue();
  }

  /** No plan at all is a broken provisioning, not an organization to give a period to. */
  @Test
  void anOrganizationWithoutAnyPlanIsADefect() {
    periods.clear();

    assertThatThrownBy(() -> activate.execute(command(30)))
        .isInstanceOf(IllegalStateException.class);
    assertThat(started).isEmpty();
  }

  @Test
  void aPeriodWithoutDaysOrWithoutItsFactsIsRefused() {
    assertThatThrownBy(() -> command(0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ActivateSubscriptionCommand(null, payment, CONFIRMED_AT, 30))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ActivateSubscriptionCommand(context, null, CONFIRMED_AT, 30))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ActivateSubscriptionCommand(context, payment, null, 30))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> activate.execute(null)).isInstanceOf(NullPointerException.class);
  }

  private ActivateSubscriptionCommand command(int days) {
    return new ActivateSubscriptionCommand(context, payment, CONFIRMED_AT, days);
  }

  private static PlanPeriod paid(boolean suspended, Instant startsAt, Instant endsAt) {
    return new PlanPeriod(PlanCode.PRO, suspended, startsAt, endsAt, 50);
  }

  private final class Periods implements ProjectQuotaRepository {

    @Override
    public List<PlanPeriod> planPeriods(TenantId tenantId) {
      assertThat(tenantId).isEqualTo(context.tenantId());
      return List.copyOf(periods);
    }

    @Override
    public Optional<LockedUsage> lockUsage(TenantId tenantId) {
      throw new AssertionError("The caller has locked the plan state already");
    }

    @Override
    public void addActiveProject(TenantId tenantId) {
      throw new AssertionError("A plan does not create projects");
    }

    @Override
    public boolean removeActiveProject(TenantId tenantId) {
      throw new AssertionError("A plan does not archive projects");
    }
  }

  private final class Subscriptions implements SubscriptionRepository {

    @Override
    public void startBaseline(TenantId tenantId, UUID subscriptionId, PlanCode plan) {
      throw new AssertionError("The baseline exists since the organization does");
    }

    @Override
    public void startPaidPeriod(
        TenantId tenantId,
        UUID subscriptionId,
        PlanCode plan,
        UUID paymentId,
        Instant startsAt,
        Instant endsAt) {
      started.add(new Started(tenantId, subscriptionId, plan, paymentId, startsAt, endsAt));
    }
  }
}
