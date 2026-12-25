package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectRepository;
import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectDescription;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionGuard;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.OffsetDateTime;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link ProjectRepository} over {@code projects} and {@code project_members}.
 *
 * <p>The insert names only the columns the runtime role may write: status, version and timestamps
 * are the column defaults, so a project is born ACTIVE at version 0 with the database's time, and
 * RETURNING reads them back (the role reads only those columns). Row-Level Security rejects a row
 * for another organization than the transaction's, and the composite foreign keys reject a creator
 * or a member who has no membership in it. Constraint violations propagate unchanged: they are
 * defects, never business outcomes.
 */
@Component
final class JdbcProjectRepository implements ProjectRepository {

  private static final String INSERT =
      """
      insert into public.projects (tenant_id, id, name, description, created_by)
      values (:tenantId, :id, :name, :description, :createdBy)
      returning status, version, created_at
      """;

  private static final String ASSIGN_MEMBER =
      """
      insert into public.project_members (tenant_id, project_id, identity_id)
      values (:tenantId, :projectId, :identityId)
      """;

  private final JdbcClient jdbc;
  private final TenantTransactionGuard guard;

  JdbcProjectRepository(JdbcClient jdbc, TenantTransactionGuard guard) {
    this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    this.guard = Objects.requireNonNull(guard, "guard");
  }

  @Override
  public Stored add(Project project) {
    guard.requireActive(project.tenantId());
    return jdbc.sql(INSERT)
        .param("tenantId", project.tenantId().value())
        .param("id", project.id().value())
        .param("name", project.name().value())
        .param("description", project.description().map(ProjectDescription::value).orElse(null))
        .param("createdBy", project.createdBy().value())
        .query((row, number) ->
            new Stored(
                status(row.getString("status")),
                row.getLong("version"),
                row.getObject("created_at", OffsetDateTime.class).toInstant()))
        .single();
  }

  @Override
  public void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member) {
    Objects.requireNonNull(projectId, "projectId");
    Objects.requireNonNull(member, "member");
    guard.requireActive(tenantId);
    jdbc.sql(ASSIGN_MEMBER)
        .param("tenantId", tenantId.value())
        .param("projectId", projectId.value())
        .param("identityId", member.value())
        .update();
  }

  // Unreachable default while projects_status_valid holds; failing is the safe answer otherwise.
  private static ProjectStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> ProjectStatus.ACTIVE;
      case "ARCHIVED" -> ProjectStatus.ARCHIVED;
      default -> throw new IllegalStateException("Unknown project status: " + stored);
    };
  }
}
