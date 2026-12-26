package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ProjectQueries} over {@code projects} and {@code project_members}.
 *
 * <p><b>One statement per page.</b> The scope chosen by the application becomes a predicate of the
 * keyset query itself: {@link ProjectReadScope#ASSIGNED} adds an {@code EXISTS} over the reader's
 * assignment (the primary key of {@code project_members}), {@link ProjectReadScope#ORGANIZATION}
 * adds nothing. The database therefore returns only readable rows, already ordered and limited, and
 * the page is never filtered in memory. The keyset predicate on {@code (created_at, id)} matches
 * the order by, so the next page starts strictly after the last row shown. Which roles get which
 * scope is not known here.
 *
 * <p>The statement text is chosen from constant fragments; every value is a bound parameter.
 */
@Component
final class JdbcProjectQueries implements ProjectQueries {

  private static final String FROM_ORGANIZATION =
      "select " + ProjectRows.COLUMNS + " from public.projects p where p.tenant_id = :tenantId";

  // The reader's assignment, through the primary key (tenant_id, project_id, identity_id). Every
  // fragment starts with a space: they are appended to one another.
  private static final String ASSIGNED_TO_READER =
      " and exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id"
          + " and pm.project_id = p.id"
          + " and pm.identity_id = :reader)";

  private static final String AFTER_POSITION = " and (p.created_at, p.id) < (:createdAt, :id)";

  private static final String NEWEST_FIRST = " order by p.created_at desc, p.id desc limit :rows";

  private static final String FIND =
      "select "
          + ProjectRows.COLUMNS
          + ", exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id and pm.project_id = p.id"
          + " and pm.identity_id = :reader) as reader_assigned"
          + " from public.projects p where p.tenant_id = :tenantId and p.id = :id";

  private static final String FIND_IN_ORGANIZATION = FROM_ORGANIZATION + " and p.id = :id";

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectQueries(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public List<ProjectDetails> page(
      TenantId tenantId,
      IdentityId reader,
      ProjectReadScope scope,
      PageRequest<ProjectCursor> page) {
    Objects.requireNonNull(reader, "reader");
    Objects.requireNonNull(scope, "scope");
    return keysetPage(tenantId, scope == ProjectReadScope.ASSIGNED ? reader : null, page);
  }

  @Override
  public List<ProjectDetails> organizationPage(TenantId tenantId, PageRequest<ProjectCursor> page) {
    return keysetPage(tenantId, null, page);
  }

  // One keyset statement for both readers: a member restricted to its assignments (reader given)
  // and the whole organization (reader null: a member that reads everything, or an integration).
  private List<ProjectDetails> keysetPage(
      TenantId tenantId, IdentityId assignedReader, PageRequest<ProjectCursor> page) {
    Objects.requireNonNull(page, "page");
    guard.requireActive(tenantId);
    String sql =
        FROM_ORGANIZATION
            + (assignedReader != null ? ASSIGNED_TO_READER : "")
            + (page.after().isPresent() ? AFTER_POSITION : "")
            + NEWEST_FIRST;
    JdbcClient.StatementSpec statement =
        jdbc.sql(sql).param("tenantId", tenantId.value()).param("rows", page.rowsToRead());
    if (assignedReader != null) {
      statement = statement.param("reader", assignedReader.value());
    }
    if (page.after().isPresent()) {
      ProjectCursor after = page.after().get();
      statement =
          statement
              .param("createdAt", OffsetDateTime.ofInstant(after.createdAt(), ZoneOffset.UTC))
              .param("id", after.id().value());
    }
    return statement.query((row, number) -> ProjectRows.details(row)).list();
  }

  @Override
  public Optional<VisibleProject> find(TenantId tenantId, ProjectId projectId, IdentityId reader) {
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(reader, "reader");
    guard.requireActive(tenantId);
    return jdbc.sql(FIND)
        .param("tenantId", tenantId.value())
        .param("id", projectId.value())
        .param("reader", reader.value())
        .query((row, number) ->
            new VisibleProject(ProjectRows.details(row), row.getBoolean("reader_assigned")))
        .optional();
  }

  @Override
  public Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId) {
    Objects.requireNonNull(projectId, "projectId");
    guard.requireActive(tenantId);
    return jdbc.sql(FIND_IN_ORGANIZATION)
        .param("tenantId", tenantId.value())
        .param("id", projectId.value())
        .query((row, number) -> ProjectRows.details(row))
        .optional();
  }
}
