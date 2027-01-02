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
 * O {@link WorkIndicatorQueries} sobre {@code projects}, {@code project_members} e {@code tasks},
 * com a role de runtime ({@code WEB-05}).
 *
 * <p><b>Um comando.</b> {@code visible} tem os projetos do alcance, com o predicado que a lista de
 * projetos usa ({@link ReadableProjects}); as tarefas só são alcançadas pelos projetos ativos dele.
 * Um comando é uma fotografia: um projeto arquivado nesse meio-tempo é contado com as tarefas dele
 * ou não é contado. A resposta é sempre exatamente uma linha, zeros incluídos, porque uma agregação
 * sem {@code group by} devolve uma linha mesmo sem tarefa nenhuma.
 *
 * <p><b>Isolamento.</b> A organização é nomeada em toda tabela, e as políticas canônicas filtram de
 * novo.
 *
 * <p><b>Custo.</b> Cresce com as tarefas da organização, e não com a plataforma: o PostgreSQL
 * percorre os projetos ativos por {@code tasks_listing (tenant_id, project_id, …)} ou, quando isso
 * custa menos, lê as tarefas da organização de uma vez. Medido com cerca de um milhão de tarefas na
 * plataforma: 17 ms para 25.000 tarefas em 50 projetos ativos, 4 ms para 4.000 tarefas em 5, menos
 * de 2 ms para os projetos de um membro. Um índice próprio foi medido e não foi criado: ver {@code
 * docs/architecture/ORGANIZATION_SUMMARY.md}.
 */
@Component
final class JdbcWorkIndicatorQueries implements WorkIndicatorQueries {

  private static final String VISIBLE =
      "with visible as (select p.id, p.status from public.projects p"
          + " where p.tenant_id = :tenantId";

  // Os nomes das situações são os que tasks_status_valid e projects_status_valid aceitam. Quais
  // estão abertas vem do domínio (TaskStatus.isOpen), ligado como parâmetro.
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
