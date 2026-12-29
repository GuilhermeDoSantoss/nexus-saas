package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PaidTerms;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.Plan;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;

/**
 * Default {@link LockProPlanOfferUseCase}: the counter's row lock first, then the catalog. A plan
 * without a price stops the purchase with an error instead of selling it for nothing.
 */
public final class DefaultLockProPlanOfferUseCase implements LockProPlanOfferUseCase {

  private final ProjectQuotaRepository quota;
  private final PlanCatalog catalog;

  public DefaultLockProPlanOfferUseCase(ProjectQuotaRepository quota, PlanCatalog catalog) {
    this.quota = Objects.requireNonNull(quota, "quota");
    this.catalog = Objects.requireNonNull(catalog, "catalog");
  }

  @Override
  public PlanOffer execute(TenantContext context) {
    Objects.requireNonNull(context, "context");
    ProjectQuotaRepository.LockedUsage usage =
        quota
            .lockUsage(context.tenantId())
            .orElseThrow(() -> new IllegalStateException("The organization has no usage counter"));
    PaidTerms terms =
        catalog
            .find(PlanCode.PRO)
            .flatMap(Plan::paidTerms)
            .orElseThrow(() -> new IllegalStateException("The catalog has no price for PRO"));
    return new PlanOffer(terms.price(), terms.periodDays(), usage.lockedAt());
  }
}
