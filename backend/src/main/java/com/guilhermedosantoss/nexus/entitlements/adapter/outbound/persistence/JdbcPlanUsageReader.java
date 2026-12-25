package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.PlanUsageReader;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link PlanUsageReader} in one statement over {@code usage}, {@code subscriptions} and {@code
 * plans}, filtered by the organization and by Row-Level Security.
 *
 * <p><b>Why one statement.</b> In READ COMMITTED every statement takes its own snapshot; reading
 * the counter and the periods separately could pair a count with periods from another moment. One
 * statement sees one snapshot, and {@code statement_timestamp()} is the instant of that snapshot,
 * the instant the plan in force is decided at. Not {@code now()}, which is the start of the
 * transaction, and not the quota lock: a read never queues with writers.
 *
 * <p>The periods are left-joined so an organization whose FREE baseline is missing still returns
 * its counter, with no periods, and the domain fails closed on it instead of the read pretending
 * the counter is missing.
 */
@Component
final class JdbcPlanUsageReader implements PlanUsageReader {

  private static final String READ =
      """
      select u.active_projects, statement_timestamp() as read_at,
             s.plan_code, s.status, s.starts_at, s.ends_at, p.active_project_limit
        from public.usage u
        left join public.subscriptions s on s.tenant_id = u.tenant_id
        left join public.plans p on p.code = s.plan_code
       where u.tenant_id = :tenantId
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcPlanUsageReader(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<Reading> read(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(READ)
        .param("tenantId", tenantId.value())
        .query(rows -> {
          Integer activeProjects = null;
          Instant readAt = null;
          List<PlanPeriod> periods = new ArrayList<>();
          while (rows.next()) {
            activeProjects = rows.getInt("active_projects");
            readAt = rows.getObject("read_at", OffsetDateTime.class).toInstant();
            if (rows.getString("plan_code") != null) {
              periods.add(PlanPeriodRows.period(rows));
            }
          }
          return activeProjects == null
              ? Optional.<Reading>empty()
              : Optional.of(new Reading(activeProjects, periods, readAt));
        });
  }
}
