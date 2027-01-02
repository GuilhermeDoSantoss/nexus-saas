package com.guilhermedosantoss.nexus.entitlements.application.port;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.UUID;

/**
 * Quais períodos pagos terminaram, e se isso já está na trilha de auditoria ({@code PAY-06},
 * ADR-012).
 *
 * <p>Não responde nada sobre o plano em vigor: ele é calculado das datas dos períodos ({@link
 * ProjectQuotaRepository#planPeriods}) e muda no instante exato, registrado ou não.
 */
public interface PlanExpirationRecords {

  /**
   * As organizações, de toda a plataforma, dos {@code limit} períodos que terminaram primeiro e não
   * foram registrados. Uma com dois períodos assim pode aparecer duas vezes.
   *
   * <p>Roda fora de qualquer transação de tenant e é só um achado: outra instância da aplicação
   * pode registrar o mesmo fim antes de quem chamou.
   */
  List<TenantId> organizationsToRecord(int limit);

  /**
   * Marca como registrado todo período pago da organização que terminou e ainda não estava, e diz
   * quais são. Tem de rodar dentro da transação de tenant de {@code tenantId}, a mesma que grava os
   * eventos de auditoria deles.
   *
   * <p>Cada período é respondido uma vez na vida, a um só: um segundo espera pelo primeiro e não
   * encontra nada. Um período interrompido nunca é respondido, porque o fim dele foi registrado
   * quando foi interrompido.
   */
  List<UUID> record(TenantId tenantId);
}
