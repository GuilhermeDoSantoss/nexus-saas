package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.UUID;

/**
 * Persistência dos períodos de plano de uma organização.
 *
 * <p>Restrita à organização: toda chamada tem de rodar dentro da transação de tenant de {@code
 * tenantId}, e a implementação recusa as demais antes de tocar no banco.
 */
public interface SubscriptionRepository {

  /**
   * Começa para a organização o período de base de {@code plan}, permanente e sem fim.
   *
   * <p>Uma segunda base para a mesma organização é recusada pelo índice único do banco, e não por
   * uma conferência prévia: numa conferência, duas chamadas simultâneas poderiam passar; no índice,
   * só uma passa.
   */
  void startBaseline(TenantId tenantId, UUID subscriptionId, PlanCode plan);

  /**
   * Começa o período de um plano pago que um pagamento comprou. Só é chamado com o estado do plano
   * da organização travado na mesma transação ({@link ProjectQuotaRepository#lockUsage}).
   *
   * <p>Um segundo período para o mesmo pagamento, ou para um pagamento de outra organização ou que
   * não existe, é recusado pelas constraints da tabela, e a transação só pode então ser desfeita.
   *
   * @param startsAt primeiro instante do período
   * @param endsAt primeiro instante depois dele
   */
  void startPaidPeriod(
      TenantId tenantId,
      UUID subscriptionId,
      PlanCode plan,
      UUID paymentId,
      Instant startsAt,
      Instant endsAt);
}
