package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanExpirationRecords;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link PlanExpirationRecords} sobre {@code subscriptions}, com a role de runtime.
 *
 * <p>As organizações vêm da função restrita {@code lookup.expirations_to_record} (ADR-013), porque
 * a role de runtime só vê as linhas de uma organização por vez, e a pergunta é sobre todas. O
 * registro é feito nas linhas de uma organização, na transação dela.
 *
 * <p>Encontrar e marcar são um comando só. Um segundo trabalhador espera pelo lock da linha, e o
 * banco avalia de novo as condições sobre o que o primeiro deixou: nada. O fim é comparado com o
 * relógio daquele momento, e não com o começo da transação, pela mesma razão do plano em vigor
 * (ADR-012, D1), e com o mesmo limite: em {@code ends_at} o período já terminou.
 *
 * <p>Outra transação pode estar com o período: um operador que o interrompe ou outro registro. A
 * espera é limitada como a do contador de consumo; passado o limite, o registro falha como erro
 * passageiro, para ser tentado de novo.
 */
@Component
final class JdbcPlanExpirationRecords implements PlanExpirationRecords {

  private static final String ORGANIZATIONS =
      "select tenant_id from lookup.expirations_to_record(:limit)";

  private static final String BOUND_LOCK_WAIT =
      "set local lock_timeout = '" + JdbcProjectQuotaRepository.LOCK_TIMEOUT + "'";

  private static final String RECORD =
      """
      update public.subscriptions
         set expiration_recorded_at = clock_timestamp()
       where tenant_id = :tenantId
         and status = 'ACTIVE'
         and ends_at <= clock_timestamp()
         and expiration_recorded_at is null
      returning id
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPlanExpirationRecords(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<TenantId> organizationsToRecord(int limit) {
    return jdbc.sql(ORGANIZATIONS)
        .param("limit", limit)
        .query((row, number) -> new TenantId(row.getObject("tenant_id", UUID.class)))
        .list();
  }

  @Override
  public List<UUID> record(TenantId tenantId) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    try {
      return jdbc.sql(RECORD).param("tenantId", tenantId.value()).query(UUID.class).list();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "A paid period of the organization");
    }
  }
}
