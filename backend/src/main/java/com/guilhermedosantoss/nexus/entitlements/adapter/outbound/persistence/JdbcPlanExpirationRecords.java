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
 * {@link PlanExpirationRecords} over {@code subscriptions}, as the runtime role.
 *
 * <p>The organizations come from the restricted function {@code lookup.expirations_to_record}
 * (ADR-013), because the runtime role sees the rows of one organization at a time and the question
 * is about all of them. The record is made on the rows of one organization, in its transaction.
 *
 * <p>Finding and marking are one statement. A second worker waits for the lock of the row, and the
 * database evaluates the conditions again on what the first one left: nothing. The end is compared
 * with the clock at that moment, and not with the start of the transaction, for the same reason as
 * the plan in force (ADR-012, D1), and with the same border: at {@code ends_at} the period is over.
 *
 * <p>Another transaction can hold the period: an operator interrupting it, or another record. The
 * wait is bounded as the one for the usage counter, and past the bound the record fails as a
 * transient error, to be tried again.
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
