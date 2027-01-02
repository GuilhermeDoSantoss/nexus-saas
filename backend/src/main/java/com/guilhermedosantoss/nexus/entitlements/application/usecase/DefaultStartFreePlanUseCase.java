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
 * O {@link StartFreePlanUseCase} padrão.
 *
 * <p>A ordem dentro da transação: ler do catálogo o plano inicial e recusá-lo se exigir pagamento,
 * depois começar o período de base, depois abrir o contador. Ler primeiro faz um catálogo errado
 * falhar antes de qualquer gravação. A transação é a de quem chama, quando há uma da mesma
 * organização (quem a roda participa dela e recusa a de outra), então uma falha aqui desfaz a
 * criação inteira.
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
