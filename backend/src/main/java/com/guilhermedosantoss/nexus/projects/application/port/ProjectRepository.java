package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;

/**
 * Storage of projects and of their member assignments ({@code projects}, {@code project_members}).
 *
 * <p>Every method runs inside the read-write tenant transaction of the project's organization;
 * Row-Level Security and the composite foreign keys keep each row in that organization.
 */
public interface ProjectRepository {

  /**
   * Inserts a new project. Status, version and timestamps are the database's defaults: the caller
   * cannot choose them.
   *
   * @return what the database assigned
   */
  Stored add(Project project);

  /**
   * Records that {@code member} takes part in the project. The member must hold a membership in the
   * same organization (foreign key); assigning twice fails on the primary key.
   */
  void assignMember(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * What the database assigned to a new project.
   *
   * @param status the stored status
   * @param version the stored version
   * @param createdAt the database's time of the transaction
   */
  record Stored(ProjectStatus status, long version, Instant createdAt) {}
}
