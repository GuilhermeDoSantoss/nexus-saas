package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.application.port.SubscriptionRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.EffectivePlan;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * O {@link ActivateSubscriptionUseCase} padrão.
 *
 * <p>Se um período está em vigor é a mesma regra da quota e da página do plano ({@link
 * EffectivePlan}), no instante da confirmação: os três nunca podem discordar sobre isso.
 *
 * <p>O evento de auditoria nomeia o período, e não o pagamento: todo OWNER e ADMIN o lê na trilha
 * geral, onde nada financeiro aparece.
 */
public final class DefaultActivateSubscriptionUseCase implements ActivateSubscriptionUseCase {

  private final ProjectQuotaRepository quota;
  private final SubscriptionRepository subscriptions;
  private final RecordAuditEventUseCase audit;

  public DefaultActivateSubscriptionUseCase(
      ProjectQuotaRepository quota,
      SubscriptionRepository subscriptions,
      RecordAuditEventUseCase audit) {
    this.quota = Objects.requireNonNull(quota, "quota");
    this.subscriptions = Objects.requireNonNull(subscriptions, "subscriptions");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public Boolean execute(ActivateSubscriptionCommand command) {
    Objects.requireNonNull(command, "command");
    TenantId tenantId = command.context().tenantId();
    Instant startsAt = command.confirmedAt();
    PlanPeriod inForce = EffectivePlan.at(quota.planPeriods(tenantId), startsAt);
    if (inForce.plan() != PlanCode.FREE) {
      return false;
    }
    UUID subscriptionId = UUID.randomUUID();
    subscriptions.startPaidPeriod(
        tenantId,
        subscriptionId,
        PlanCode.PRO,
        command.paymentId(),
        startsAt,
        // Dias de 24 horas, e não de calendário: o período dura o mesmo onde quer que a organização
        // esteja, e seja o que for que os relógios dela façam nesse tempo.
        startsAt.plus(Duration.ofDays(command.periodDays())));
    audit.execute(
        AuditRecord.bySystem(
            command.context(), AuditAction.SUBSCRIPTION_ACTIVATED, subscriptionId.toString()));
    return true;
  }
}
