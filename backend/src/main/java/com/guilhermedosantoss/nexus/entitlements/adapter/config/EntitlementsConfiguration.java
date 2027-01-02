package com.guilhermedosantoss.nexus.entitlements.adapter.config;

import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanCatalog;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.UsageRepository;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultFindExpiredPlansUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultGetEntitlementSummaryUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultIsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultLockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultLockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultRecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultRecordPlanExpirationUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.DefaultStartFreePlanUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.FindExpiredPlansUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.GetEntitlementSummaryUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordPlanExpirationUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReleaseProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ReserveProjectSlotUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.StartFreePlanUseCase;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Monta os casos de uso de {@code entitlements}. A camada de aplicação continua sem o Spring; este
 * é o único lugar que sabe qual adaptador implementa qual porta.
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

  @Bean
  LockProjectQuotaUseCase lockProjectQuotaUseCase(ProjectQuotaRepository quota) {
    return new DefaultLockProjectQuotaUseCase(quota);
  }

  @Bean
  ReleaseProjectSlotUseCase releaseProjectSlotUseCase(ProjectQuotaRepository quota) {
    return new DefaultReleaseProjectSlotUseCase(quota);
  }

  @Bean
  GetEntitlementSummaryUseCase getEntitlementSummaryUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PlanUsageReader reader) {
    return new DefaultGetEntitlementSummaryUseCase(guard, transactions, reader);
  }

  @Bean
  LockProPlanOfferUseCase lockProPlanOfferUseCase(
      ProjectQuotaRepository quota, PlanCatalog catalog) {
    return new DefaultLockProPlanOfferUseCase(quota, catalog);
  }

  @Bean
  IsPaidPlanInForceUseCase isPaidPlanInForceUseCase(PlanUsageReader reader) {
    return new DefaultIsPaidPlanInForceUseCase(reader);
  }

  @Bean
  ActivateSubscriptionUseCase activateSubscriptionUseCase(
      ProjectQuotaRepository quota,
      SubscriptionRepository subscriptions,
      RecordAuditEventUseCase audit) {
    return new DefaultActivateSubscriptionUseCase(quota, subscriptions, audit);
  }

  @Bean
  FindExpiredPlansUseCase findExpiredPlansUseCase(PlanExpirationRecords expirations) {
    return new DefaultFindExpiredPlansUseCase(expirations);
  }

  @Bean
  RecordEndedPeriodsUseCase recordEndedPeriodsUseCase(
      PlanExpirationRecords expirations, RecordAuditEventUseCase audit) {
    return new DefaultRecordEndedPeriodsUseCase(expirations, audit);
  }

  @Bean
  RecordPlanExpirationUseCase recordPlanExpirationUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      RecordEndedPeriodsUseCase endedPeriods) {
    return new DefaultRecordPlanExpirationUseCase(access, transactions, endedPeriods);
  }
}
