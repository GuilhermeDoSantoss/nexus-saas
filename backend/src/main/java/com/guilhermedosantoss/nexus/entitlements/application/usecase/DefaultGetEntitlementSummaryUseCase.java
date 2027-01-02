package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader.Reading;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.ProjectQuota;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Objects;
import java.util.Optional;

/**
 * O {@link GetEntitlementSummaryUseCase} padrão.
 *
 * <p>Primeiro a matriz ({@code PLAN_READ_USAGE}, todos os papéis), depois uma transação de tenant
 * só de leitura com um comando só ({@link PlanUsageReader}). O plano em vigor e a situação de estar
 * acima do limite são decididos pelas mesmas regras de domínio que a reserva usa ({@link
 * EffectivePlan}, {@link ProjectQuota}), então a tela nunca pode discordar do que uma criação faria
 * naquele instante. O instante é o do banco, lido com os dados; sem o lock da quota, é uma
 * fotografia que uma criação simultânea pode envelhecer um momento depois, que é o que uma leitura
 * responde.
 *
 * <p>Recusa por segurança: uma organização sem contador de consumo ou sem o FREE de base é um erro
 * interno, nunca uma resposta sem limites.
 */
public final class DefaultGetEntitlementSummaryUseCase implements GetEntitlementSummaryUseCase {

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PlanUsageReader reader;

  public DefaultGetEntitlementSummaryUseCase(
      PermissionGuard guard, TenantTransactionRunner transactions, PlanUsageReader reader) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.reader = Objects.requireNonNull(reader, "reader");
  }

  @Override
  public EntitlementSummary execute(TenantAccess access) {
    Objects.requireNonNull(access, "access");
    guard.require(access, Permission.PLAN_READ_USAGE, ResourceFacts.none());
    Reading reading =
        transactions.read(
            access.context(),
            () ->
                reader
                    .read(access.context().tenantId())
                    .orElseThrow(
                        () -> new IllegalStateException("The organization has no usage counter")));
    PlanPeriod inForce = EffectivePlan.at(reading.periods(), reading.readAt());
    ProjectQuota quota = new ProjectQuota(reading.activeProjects(), inForce.activeProjectLimit());
    boolean paid = inForce.plan() != PlanCode.FREE;
    return new EntitlementSummary(
        inForce.plan(),
        paid ? Optional.of(inForce.startsAt()) : Optional.empty(),
        paid ? Optional.ofNullable(inForce.endsAt()) : Optional.empty(),
        quota.limit(),
        quota.activeProjects(),
        quota.slotsLeft(),
        quota.isOverLimit(),
        reading.readAt());
  }
}
