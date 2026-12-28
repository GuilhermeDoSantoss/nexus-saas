package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;
import com.guilhermedosantoss.nexus.projects.application.port.WorkIndicatorQueries;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link WorkIndicatorQueries} over {@code projects}, {@code project_members} and {@code tasks}, as
 * the runtime role ({@code WEB-05}).
 *
 * <p><b>One statement.</b> {@code visible} holds the projects of the scope, with the predicate the
 * project list uses ({@link ReadableProjects}); the tasks are reached only through its active
 * projects. One statement is one snapshot: a project archived meanwhile is either counted with its
 * tasks or not at all. The answer is always exactly one row, zeros included, because an aggregate
 * without {@code group by} returns one row even over no task.
 *
 * <p><b>Isolation.</b> The organization is named in every table and the canonical policies filter
 * again.
 *
 * <p><b>Cost.</b> It grows with the tasks of the organization, not with the platform: PostgreSQL
 * walks the active projects through {@code tasks_listing (tenant_id, project_id, …)} or, when that
 * costs less, reads the tasks of the organization at once. Measured with about one million tasks on
 * the platform: 17 ms for 25,000 tasks in 50 active projects, 4 ms for 4,000 tasks in 5, under 2 ms
 * for a member's own projects. An index of its own was measured and not created: see {@code
 * docs/architecture/ORGANIZATION_SUMMARY.md}.
 */
@Component
final class JdbcWorkIndicatorQueries implements WorkIndicatorQueries {

  private static final String VISIBLE =
      "with visible as (select p.id, p.status from public.projects p"
          + " where p.tenant_id = :tenantId";

  // The names of the statuses are the ones tasks_status_valid and projects_status_valid accept.
  // Which statuses are open comes from the domain (TaskStatus.isOpen), bound as a parameter.
  private static final String COUNTS =
      """
      )
      select (select count(*) from visible where status = 'ACTIVE') as active_projects,
             (select count(*) from visible where status = 'ARCHIVED') as archived_projects,
             count(*) filter (where t.status = 'TODO') as todo,
             count(*) filter (where t.status = 'IN_PROGRESS') as in_progress,
             count(*) filter (where t.status = 'BLOCKED') as blocked,
             count(*) filter (where t.status = 'DONE') as done,
             count(*) filter (where t.status = 'CANCELED') as canceled,
             count(*) filter (where t.due_date < :today and t.status in (:openStatuses)) as overdue
        from visible v
        join public.tasks t on t.tenant_id = :tenantId and t.project_id = v.id
       where v.status = 'ACTIVE'
      """;

  private static final List<String> OPEN_STATUSES =
      Arrays.stream(TaskStatus.values()).filter(TaskStatus::isOpen).map(Enum::name).toList();

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcWorkIndicatorQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public WorkIndicators indicators(
      TenantId tenantId, IdentityId reader, ProjectReadScope scope, LocalDate today) {
    Objects.requireNonNull(reader, "reader");
    Objects.requireNonNull(scope, "scope");
    Objects.requireNonNull(today, "today");
    guard.requireActive(tenantId);
    JdbcClient.StatementSpec statement =
        jdbc.sql(VISIBLE + ReadableProjects.predicate(scope) + COUNTS)
            .param("tenantId", tenantId.value())
            .param("today", today)
            .param("openStatuses", OPEN_STATUSES);
    if (scope == ProjectReadScope.ASSIGNED) {
      statement = statement.param("reader", reader.value());
    }
    return statement.query(JdbcWorkIndicatorQueries::toIndicators).single();
  }

  private static WorkIndicators toIndicators(ResultSet row, int number) throws SQLException {
    return new WorkIndicators(
        row.getLong("active_projects"),
        row.getLong("archived_projects"),
        row.getLong("todo"),
        row.getLong("in_progress"),
        row.getLong("blocked"),
        row.getLong("done"),
        row.getLong("canceled"),
        row.getLong("overdue"));
  }
}
