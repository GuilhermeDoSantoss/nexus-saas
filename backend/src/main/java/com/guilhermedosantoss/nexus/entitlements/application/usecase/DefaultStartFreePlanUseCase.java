package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import java.util.Objects;
import java.util.UUID;

/**
 * Default {@link StartFreePlanUseCase}.
 *
 * <p>Order inside the transaction: read the starting plan from the catalog and refuse it if it
 * requires a payment, then start the baseline period, then open the counter. Reading first means a
 * wrong catalog fails before anything is written. The transaction is the caller's when there is one
 * for the same organization (the runner joins it and refuses another organization's), so a failure
 * here rolls the whole provisioning back.
 */
public final class DefaultStartFreePlanUseCase implements StartFreePlanUseCase {

  private final TenantTransactionRunner transactions;
  private final PlanCatalog catalog;
  private final SubscriptionRepository subscriptions;
  private final UsageRepository usage;

  public DefaultStartFreePlanUseCase(
      TenantTransactionRunner transactions,
      PlanCatalog catalog,
      SubscriptionRepository subscriptions,
      UsageRepository usage) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.catalog = Objects.requireNonNull(catalog, "catalog");
    this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
    this.usage = Objects.requireNonNull(usage, "usage");
  }

  @Override
  public void execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    transactions.run(
        context,
        () -> {
          PlanCode code = PlanCode.startingPlan();
          Plan plan =
              catalog
                  .find(code)
                  .orElseThrow(
                      () -> new IllegalStateException("The plan catalog has no " + code + " plan"))
                  .requireStartableWithoutPayment();
          subscriptions.startBaseline(context.tenantId(), UUID.randomUUID(), plan.code());
          usage.open(context.tenantId());
        });
  }
}
