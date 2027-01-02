package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.port.TaskStore;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.task.Task;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskDescription;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskId;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskStatus;
import com.guilhermedosantoss.nexus.projects.domain.task.TaskTitle;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * O {@link TaskStore} sobre {@code tasks} (TSK-01), com a role de runtime.
 *
 * <p>Todo comando nomeia a organização e roda sob a política {@code tasks_tenant_isolation}: uma
 * tarefa de outra organização não é vista nem gravada, sejam quais forem os identificadores. A
 * inserção só nomeia as colunas que a role de runtime pode gravar, então uma tarefa nasce {@code
 * TODO} na versão 0 com a hora do banco; a atualização grava as cinco colunas que podem mudar e
 * compara a versão lida, enquanto o trigger {@code tasks_stamp_revision} avança a versão e a data
 * da mudança. As situações são gravadas com os nomes das constantes de {@code TaskStatus}: a
 * escrita usa {@code name()}, e a leitura converte o texto gravado de volta e falha com um valor
 * desconhecido. Renomear uma constante, portanto, muda o que é gravado e exige, na mesma alteração,
 * uma migration das linhas gravadas e de {@code tasks_status_valid}.
 */
@Component
final class JdbcTaskStore implements TaskStore {

  private static final String COLUMNS =
      "tenant_id, id, project_id, title, description, status, assignee_identity_id, due_date,"
          + " created_by, created_at, updated_at, version";

  private static final String INSERT =
      "insert into public.tasks (tenant_id, id, project_id, title, description,"
          + " assignee_identity_id, due_date, created_by)"
          + " values (:tenantId, :id, :projectId, :title, :description, :assignee, :dueDate,"
          + " :createdBy)"
          + " returning "
          + COLUMNS;

  private static final String FIND =
      "select " + COLUMNS + " from public.tasks where tenant_id = :tenantId and id = :id";

  private static final String UPDATE =
      """
      update public.tasks
         set title = :title, description = :description, status = :status,
             assignee_identity_id = :assignee, due_date = :dueDate
       where tenant_id = :tenantId and id = :id and version = :version
      returning version, updated_at
      """;

  // Servido por tasks_by_assignee (tenant_id, assignee_identity_id, project_id).
  private static final String UNASSIGN_IN_PROJECT =
      """
      with unassigned as (
        update public.tasks set assignee_identity_id = null
         where tenant_id = :tenantId and project_id = :projectId
           and assignee_identity_id = :member
        returning id
      )
      select id from unassigned order by id
      """;

  private static final String UNASSIGN_EVERYWHERE =
      """
      with unassigned as (
        update public.tasks set assignee_identity_id = null
         where tenant_id = :tenantId and assignee_identity_id = :member
        returning id
      )
      select id from unassigned order by id
      """;

  // Servido por tasks_by_assignee e depois pela chave primária do projeto. As situações abertas vêm
  // do domínio (TaskStatus.isOpen) e são ligadas como texto, nunca escritas no comando.
  private static final String UNASSIGN_OPEN_IN_ACTIVE_PROJECTS =
      """
      with unassigned as (
        update public.tasks t set assignee_identity_id = null
          from public.projects p
         where t.tenant_id = :tenantId and t.assignee_identity_id = :member
           and t.status in (:openStatuses)
           and p.tenant_id = t.tenant_id and p.id = t.project_id and p.status = 'ACTIVE'
        returning t.id
      )
      select id from unassigned order by id
      """;

  private static final List<String> OPEN_STATUSES =
      Arrays.stream(TaskStatus.values()).filter(TaskStatus::isOpen).map(Enum::name).toList();

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcTaskStore(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public StoredTask insert(Task task) {
    Objects.requireNonNull(task, "task");
    guard.requireActive(task.tenantId());
    return jdbc.sql(INSERT)
        .param("tenantId", task.tenantId().value())
        .param("id", task.id().value())
        .param("projectId", task.projectId().value())
        .param("title", task.title().value())
        .param("description", task.description().map(TaskDescription::value).orElse(null))
        .param("assignee", task.assignee().map(IdentityId::value).orElse(null))
        .param("dueDate", task.dueDate().orElse(null))
        .param("createdBy", task.createdBy().value())
        .query(JdbcTaskStore::toStored)
        .single();
  }

  @Override
  public Optional<StoredTask> find(TenantId tenantId, TaskId taskId) {
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", taskId.value())
        .query(JdbcTaskStore::toStored)
        .optional();
  }

  @Override
  public Optional<Revision> update(Task changed, long readVersion) {
    Objects.requireNonNull(changed, "changed");
    guard.requireActive(changed.tenantId());
    return jdbc.sql(UPDATE)
        .param("tenantId", changed.tenantId().value())
        .param("id", changed.id().value())
        .param("version", readVersion)
        .param("title", changed.title().value())
        .param("description", changed.description().map(TaskDescription::value).orElse(null))
        .param("status", changed.status().name())
        .param("assignee", changed.assignee().map(IdentityId::value).orElse(null))
        .param("dueDate", changed.dueDate().orElse(null))
        .query((row, number) ->
            new Revision(row.getLong("version"), ProjectRows.instant(row, "updated_at")))
        .optional();
  }

  @Override
  public List<TaskId> unassignInProject(TenantId tenantId, ProjectId projectId, IdentityId member) {
    guard.requireActive(tenantId);
    return jdbc
        .sql(UNASSIGN_IN_PROJECT)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("member", member.value())
        .query(UUID.class)
        .list()
        .stream()
        .map(TaskId::new)
        .toList();
  }

  @Override
  public List<TaskId> unassignOpenInActiveProjects(TenantId tenantId, IdentityId member) {
    guard.requireActive(tenantId);
    return jdbc
        .sql(UNASSIGN_OPEN_IN_ACTIVE_PROJECTS)
        .param("tenantId", tenantId.value())
        .param("member", member.value())
        .param("openStatuses", OPEN_STATUSES)
        .query(UUID.class)
        .list()
        .stream()
        .map(TaskId::new)
        .toList();
  }

  @Override
  public List<TaskId> unassignEverywhere(TenantId tenantId, IdentityId member) {
    guard.requireActive(tenantId);
    return jdbc
        .sql(UNASSIGN_EVERYWHERE)
        .param("tenantId", tenantId.value())
        .param("member", member.value())
        .query(UUID.class)
        .list()
        .stream()
        .map(TaskId::new)
        .toList();
  }

  private static StoredTask toStored(ResultSet row, int number) throws SQLException {
    Task task =
        Task.stored(
            new TenantId(row.getObject("tenant_id", UUID.class)),
            new TaskId(row.getObject("id", UUID.class)),
            new ProjectId(row.getObject("project_id", UUID.class)),
            new TaskTitle(row.getString("title")),
            Optional.ofNullable(row.getString("description")).map(TaskDescription::new),
            status(row.getString("status")),
            Optional.ofNullable(row.getObject("assignee_identity_id", UUID.class))
                .map(IdentityId::new),
            Optional.ofNullable(row.getObject("due_date", LocalDate.class)),
            new IdentityId(row.getObject("created_by", UUID.class)));
    return new StoredTask(
        task,
        row.getLong("version"),
        ProjectRows.instant(row, "created_at"),
        ProjectRows.instant(row, "updated_at"));
  }

  // Caso padrão inalcançável enquanto tasks_status_valid valer; falhar é a resposta segura se um
  // dia não valer.
  private static TaskStatus status(String stored) {
    return switch (stored) {
      case "TODO" -> TaskStatus.TODO;
      case "IN_PROGRESS" -> TaskStatus.IN_PROGRESS;
      case "BLOCKED" -> TaskStatus.BLOCKED;
      case "DONE" -> TaskStatus.DONE;
      case "CANCELED" -> TaskStatus.CANCELED;
      default -> throw new IllegalStateException("Unknown task status in storage");
    };
  }
}
