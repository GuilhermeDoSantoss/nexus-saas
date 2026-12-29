package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PaidTerms;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * The order and the refusals of starting the FREE plan, without a database: everything happens
 * inside the tenant transaction of the organization, the catalog is read before anything is
 * written, and a wrong catalog writes nothing.
 */
class DefaultStartFreePlanUseCaseTest {

  private final TenantContext context =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));
  private final List<String> events = new ArrayList<>();

  @Test
  void startsTheFreeBaselineAndOpensTheCounterInsideTheOrganizationsTransaction() {
    useCase(Optional.of(new Plan(PlanCode.FREE, 5, Optional.empty()))).execute(context);

    assertThat(events)
        .containsExactly(
            "begin " + context.tenantId(),
            "baseline FREE for " + context.tenantId(),
            "usage for " + context.tenantId(),
            "end");
  }

  @Test
  void aCatalogWithoutFreeWritesNothing() {
    assertThatThrownBy(() -> useCase(Optional.empty()).execute(context))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("FREE");
    assertThat(events).containsExactly("begin " + context.tenantId());
  }

  @Test
  void aFreePlanThatWouldRequireAPaymentIsRefusedAndWritesNothing() {
    Plan paidFree = new Plan(PlanCode.FREE, 5, Optional.of(new PaidTerms(Money.brl(4990), 30)));

    assertThatThrownBy(() -> useCase(Optional.of(paidFree)).execute(context))
        .isInstanceOf(IllegalStateException.class);
    assertThat(events).containsExactly("begin " + context.tenantId());
  }

  @Test
  void aMissingContextIsRefused() {
    assertThatThrownBy(() -> useCase(Optional.empty()).execute(null))
        .isInstanceOf(NullPointerException.class);
    assertThat(events).isEmpty();
  }

  private StartFreePlanUseCase useCase(Optional<Plan> free) {
    TenantTransactionRunner transactions =
        new TenantTransactionRunner() {
          @Override
          public <T> T execute(TenantContext tenant, Supplier<T> work) {
            events.add("begin " + tenant.tenantId());
            T result = work.get();
            events.add("end");
            return result;
          }

          @Override
          public <T> T read(TenantContext tenant, Supplier<T> work) {
            throw new AssertionError("starting a plan writes");
          }
        };
    PlanCatalog catalog = code -> code == PlanCode.FREE ? free : Optional.empty();
    SubscriptionRepository subscriptions =
        new SubscriptionRepository() {
          @Override
          public void startBaseline(TenantId tenant, UUID id, PlanCode plan) {
            events.add("baseline " + plan + " for " + tenant);
          }

          @Override
          public void startPaidPeriod(
              TenantId tenant,
              UUID id,
              PlanCode plan,
              UUID payment,
              Instant startsAt,
              Instant endsAt) {
            throw new AssertionError("a new organization has paid for nothing");
          }
        };
    UsageRepository usage = tenant -> events.add("usage for " + tenant);
    return new DefaultStartFreePlanUseCase(transactions, catalog, subscriptions, usage);
  }
}
