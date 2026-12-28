package com.guilhermedosantoss.nexus.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Tasks in a chosen status, written as the superuser in tests only: through the product a task is
 * born {@code TODO} and walks the state machine, which a test that only counts tasks does not need
 * to repeat. Not reachable by the runtime role.
 */
public final class TaskFixture {

  private TaskFixture() {}

  /** A task of {@code project} in {@code status}; {@code dueDate} may be {@code null}. */
  public static TaskId task(
      TenantId tenant, ProjectId project, IdentityId creator, TaskStatus status, LocalDate dueDate)
      throws SQLException {
    TaskId id = new TaskId(UUID.randomUUID());
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "insert into public.tasks (tenant_id, id, project_id, title, status, due_date,"
                    + " created_by) values (?, ?, ?, 'Tarefa', ?, ?, ?)")) {
      statement.setObject(1, tenant.value());
      statement.setObject(2, id.value());
      statement.setObject(3, project.value());
      statement.setString(4, status.name());
      statement.setObject(5, dueDate);
      statement.setObject(6, creator.value());
      assertThat(statement.executeUpdate()).isEqualTo(1);
    }
    return id;
  }
}
