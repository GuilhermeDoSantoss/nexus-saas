package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;

/**
 * O {@link RecordPlanExpirationUseCase} padrão: uma transação curta da organização.
 *
 * <p><b>Ele não pega o lock da quota</b> ({@code usage}), ao contrário de tudo o que depende do
 * plano em vigor: nada é decidido aqui, e uma rotina não pode fazer a criação de um projeto
 * esperar. A linha do período basta para impedir duas instâncias, ou um operador que interrompe o
 * plano naquele momento, de gravarem ambos o fim dele (ADR-006).
 */
public final class DefaultRecordPlanExpirationUseCase implements RecordPlanExpirationUseCase {

  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;
  private final RecordEndedPeriodsUseCase endedPeriods;

  public DefaultRecordPlanExpirationUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      RecordEndedPeriodsUseCase endedPeriods) {
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.endedPeriods = Objects.requireNonNull(endedPeriods, "endedPeriods");
  }

  @Override
  public void execute(TenantId tenantId) {
    Objects.requireNonNull(tenantId, "tenantId");
    TenantContext context = access.contextOf(tenantId);
    transactions.run(context, () -> endedPeriods.execute(context));
  }
}
