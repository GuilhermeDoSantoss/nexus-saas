package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.TaskCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.TaskFilter;
import com.guilhermedosantoss.nexus.projects.application.port.TaskQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link TaskQueries} sobre {@code tasks} (TSK-02), com a role de runtime.
 *
 * <p><b>A página.</b> Da mais recente à mais antiga, com desempate pelo identificador: {@code order
 * by created_at desc, id desc}, as colunas de {@code tasks_listing (tenant_id, project_id,
 * created_at desc, id desc)}, então o índice é lido em ordem e para depois de {@code limit + 1}
 * linhas. O predicado de continuação {@code (created_at, id) < (:createdAt, :id)} segue
 * estritamente depois da última tarefa mostrada, estável com inserções simultâneas. Os filtros
 * opcionais são predicados fixos do mesmo comando, com valores ligados; nada da requisição é
 * emendado no texto do SQL.
 *
 * <p>Todo comando nomeia a organização e o projeto e roda sob {@code tasks_tenant_isolation}: uma
 * tarefa de outra organização ou projeto nunca é devolvida.
 */
@Component
final class JdbcTaskQueries implements TaskQueries {

  private static final String COLUMNS =
      "id, project_id, title, description, status, assignee_identity_id, due_date, created_by,"
          + " created_at, updated_at, version";

  private static final String FIND =
      "select "
          + COLUMNS
          + " from public.tasks where tenant_id = :tenantId and project_id = :projectId"
          + " and id = :id";

  private static final String PAGE =
      "select "
          + COLUMNS
          + " from public.tasks"
          + " where tenant_id = :tenantId and project_id = :projectId";
  private static final String BY_STATUS = " and status = :status";
  private static final String BY_ASSIGNEE = " and assignee_identity_id = :assignee";
  private static final String AFTER = " and (created_at, id) < (:createdAt, :afterId)";
  private static final String ORDER = " order by created_at desc, id desc limit :rows";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcTaskQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<TaskDetails> page(
      TenantId tenantId, ProjectId projectId, TaskFilter filter, PageRequest<TaskCursor> page) {
    guard.requireActive(tenantId);
    StringBuilder sql = new StringBuilder(PAGE);
    filter.status().ifPresent(status -> sql.append(BY_STATUS));
    filter.assignee().ifPresent(assignee -> sql.append(BY_ASSIGNEE));
    page.after().ifPresent(after -> sql.append(AFTER));
    sql.append(ORDER);
    JdbcClient.StatementSpec statement =
        jdbc.sql(sql.toString())
            .param("tenantId", tenantId.value())
            .param("projectId", projectId.value())
            .param("rows", page.rowsToRead());
    if (filter.status().isPresent()) {
      statement = statement.param("status", filter.status().get().name());
    }
    if (filter.assignee().isPresent()) {
      statement = statement.param("assignee", filter.assignee().get().value());
    }
    if (page.after().isPresent()) {
      statement =
          statement
              .param(
                  "createdAt",
                  OffsetDateTime.ofInstant(page.after().get().createdAt(), ZoneOffset.UTC))
              .param("afterId", page.after().get().id().value());
    }
    return statement.query(JdbcTaskQueries::toDetails).list();
  }

  @Override
  public Optional<TaskDetails> find(TenantId tenantId, ProjectId projectId, TaskId taskId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("id", taskId.value())
        .query(JdbcTaskQueries::toDetails)
        .optional();
  }

  private static TaskDetails toDetails(ResultSet row, int number) throws SQLException {
    return new TaskDetails(
        new TaskId(row.getObject("id", UUID.class)),
        new ProjectId(row.getObject("project_id", UUID.class)),
        row.getString("title"),
        Optional.ofNullable(row.getString("description")),
        TaskStatus.valueOf(status(row.getString("status"))),
        Optional.ofNullable(row.getObject("assignee_identity_id", UUID.class)).map(IdentityId::new),
        Optional.ofNullable(row.getObject("due_date", LocalDate.class)),
        new IdentityId(row.getObject("created_by", UUID.class)),
        ProjectRows.instant(row, "created_at"),
        ProjectRows.instant(row, "updated_at"),
        row.getLong("version"));
  }

  // Os nomes gravados são os do enum, limitados por tasks_status_valid; qualquer outra coisa falha.
  private static String status(String stored) {
    return switch (stored) {
      case "TODO", "IN_PROGRESS", "BLOCKED", "DONE", "CANCELED" -> stored;
      default -> throw new IllegalStateException("Unknown task status in storage");
    };
  }
}
