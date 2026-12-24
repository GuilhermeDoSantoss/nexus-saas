package com.guilhermedosantoss.nexus.entitlements.adapter.config;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultStartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the use cases of {@code entitlements}. The application layer stays free of Spring; this is
 * the only place that knows which adapter implements which port.
 */
@Configuration(proxyBeanMethods = false)
class EntitlementsConfiguration {

  @Bean
  StartFreePlanUseCase startFreePlanUseCase(
      TenantTransactionRunner transactions,
      PlanCatalog catalog,
      SubscriptionRepository subscriptions,
      UsageRepository usage) {
    return new DefaultStartFreePlanUseCase(transactions, catalog, subscriptions, usage);
  }

  @Bean
  ReserveProjectSlotUseCase reserveProjectSlotUseCase(ProjectQuotaRepository quota) {
    return new DefaultReserveProjectSlotUseCase(quota);
  }
}
