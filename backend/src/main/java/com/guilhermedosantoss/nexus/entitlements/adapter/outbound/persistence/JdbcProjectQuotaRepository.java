package com.guilhermedosantoss.nexus.entitlements.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.entitlements.application.port.ProjectQuotaRepository;
import com.guilhermedosantoss.nexus.entitlements.domain.plan.PlanCode;
import com.guilhermedosantoss.nexus.entitlements.domain.quota.PlanPeriod;
import com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence.LockWaitTimeouts;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ProjectQuotaRepository} over {@code usage}, {@code subscriptions} and {@code plans}.
 *
 * <p>The {@code usage} row is the quota mutex of the organization (ADR-006): {@link #lockUsage}
 * takes it {@code FOR UPDATE} under a transaction-local {@code lock_timeout}, and {@link
 * #addActiveProject} advances it in the same transaction. The {@code
 * usage_active_projects_not_negative} constraint keeps the count from going below zero; the upper
 * bound is the plan's, decided by the domain while the lock is held, because it changes with the
 * plan in force and cannot be a static constraint. Limits are read from {@code plans}, the single
 * source of the numbers (ENT-01): none is written in code.
 */
@Component
final class JdbcProjectQuotaRepository implements ProjectQuotaRepository {

  /**
   * How long a reservation waits for the counter another one holds. A creation holds it for a few
   * statements with no external call, so a longer wait means something is stuck; the caller gets a
   * retryable error ({@code 503}) instead of holding a connection indefinitely. The same bound as
   * member administration.
   */
  static final String LOCK_TIMEOUT = "5s";

  // SET LOCAL: the bound lasts until the end of this transaction and never leaks to the pooled
  // connection. A literal, because SET takes no bind parameter.
  private static final String BOUND_LOCK_WAIT = "set local lock_timeout = '" + LOCK_TIMEOUT + "'";

  // In READ COMMITTED a transaction that waited here reads the count the previous holder committed,
  // never a stale one.
  private static final String LOCK_USAGE =
      """
      select active_projects
        from public.usage
       where tenant_id = :tenantId
         for update
      """;

  // The instant the plan in force is decided at (ENT-04, decision D1): the database's wall clock,
  // read once, in its own statement, after the lock above is held. Not now(): that is the
  // transaction's start time, and a transaction that began before a PRO period ended but waited
  // here until after its end would still see PRO. Not clock_timestamp() inside the locking
  // statement either: its value there may be computed before the wait. One clock for every
  // instance of the application, under the same lock that serializes the decision.
  private static final String CLOCK_AFTER_LOCK = "select clock_timestamp()";

  private static final String PLAN_PERIODS =
      """
      select s.plan_code, s.status, s.starts_at, s.ends_at, p.active_project_limit
        from public.subscriptions s
        join public.plans p on p.code = s.plan_code
       where s.tenant_id = :tenantId
      """;

  private static final String ADD_ACTIVE_PROJECT =
      """
      update public.usage
         set active_projects = active_projects + 1, updated_at = now()
       where tenant_id = :tenantId
      """;

  // The floor is in the statement: a counter at zero is left alone and reported, never decremented.
  private static final String REMOVE_ACTIVE_PROJECT =
      """
      update public.usage
         set active_projects = active_projects - 1, updated_at = now()
       where tenant_id = :tenantId and active_projects > 0
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectQuotaRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Optional<LockedUsage> lockUsage(TenantId tenantId) {
    guard.requireActive(tenantId);
    jdbc.sql(BOUND_LOCK_WAIT).update();
    Optional<Integer> activeProjects;
    try {
      activeProjects =
          jdbc.sql(LOCK_USAGE)
              .param("tenantId", tenantId.value())
              .query((row, number) -> row.getInt("active_projects"))
              .optional();
    } catch (DataAccessException failure) {
      throw LockWaitTimeouts.asTransient(failure, "The usage counter");
    }
    return activeProjects.map(count ->
        new LockedUsage(
            count, jdbc.sql(CLOCK_AFTER_LOCK).query(OffsetDateTime.class).single().toInstant()));
  }

  @Override
  public List<PlanPeriod> planPeriods(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(PLAN_PERIODS)
        .param("tenantId", tenantId.value())
        .query((row, number) -> {
          OffsetDateTime endsAt = row.getObject("ends_at", OffsetDateTime.class);
          return new PlanPeriod(
              PlanCode.valueOf(row.getString("plan_code")),
              "SUSPENDED".equals(row.getString("status")),
              row.getObject("starts_at", OffsetDateTime.class).toInstant(),
              endsAt == null ? null : endsAt.toInstant(),
              row.getInt("active_project_limit"));
        })
        .list();
  }

  @Override
  public void addActiveProject(TenantId tenantId) {
    guard.requireActive(tenantId);
    int updated = jdbc.sql(ADD_ACTIVE_PROJECT).param("tenantId", tenantId.value()).update();
    if (updated != 1) {
      throw new IllegalStateException("The usage counter of the organization was not updated");
    }
  }

  @Override
  public boolean removeActiveProject(TenantId tenantId) {
    guard.requireActive(tenantId);
    return jdbc.sql(REMOVE_ACTIVE_PROJECT).param("tenantId", tenantId.value()).update() == 1;
  }
}
