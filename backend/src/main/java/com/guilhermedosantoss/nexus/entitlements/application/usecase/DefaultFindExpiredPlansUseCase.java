package com.guilhermedosantoss.nexus.entitlements.application.usecase;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;

/** O {@link FindExpiredPlansUseCase} padrão, sobre a consulta restrita dos vencimentos. */
public final class DefaultFindExpiredPlansUseCase implements FindExpiredPlansUseCase {

  /**
   * Quantos fins uma rodada registra. Cada um é uma transação curta, e o que sobrar continua lá na
   * rodada seguinte.
   */
  static final int ROUND = 100;

  private final PlanExpirationRecords expirations;

  public DefaultFindExpiredPlansUseCase(PlanExpirationRecords expirations) {
    this.expirations = Objects.requireNonNull(expirations, "expirations");
  }

  @Override
  public List<TenantId> execute() {
    return expirations.organizationsToRecord(ROUND);
  }
}
