package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectCursor;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;

/**
 * Reads projects for listing and display (PRJ-02).
 *
 * <p>Every method runs inside the tenant transaction of {@code tenantId}; Row-Level Security keeps
 * every row in that organization. Whom a project is visible to is the application's decision
 * ({@link ProjectReadScope}, or the assignment fact returned by {@link #find}); this port
 * translates it into predicates and never decides it.
 */
public interface ProjectQueries {

  /**
   * Up to {@link PageRequest#rowsToRead()} projects of {@code scope}, newest first, strictly after
   * the page's position: the visibility predicate is part of the same query, so the page is cut
   * from readable projects only and a reader never receives a short page because others were
   * hidden. No count query is made.
   *
   * @param reader the member reading; only {@link ProjectReadScope#ASSIGNED} looks at it
   */
  List<ProjectDetails> page(
      TenantId tenantId,
      IdentityId reader,
      ProjectReadScope scope,
      PageRequest<ProjectCursor> page);

  /**
   * The project and whether {@code reader} is assigned to it, in one statement; empty when no
   * project of the organization has that identifier. The caller decides visibility from the fact.
   */
  Optional<VisibleProject> find(TenantId tenantId, ProjectId projectId, IdentityId reader);

  /**
   * Up to {@link PageRequest#rowsToRead()} projects of the whole organization, newest first,
   * strictly after the page's position: the read of an integration ({@code API-07}), which acts for
   * the organization and has no assignment to filter by.
   */
  List<ProjectDetails> organizationPage(TenantId tenantId, PageRequest<ProjectCursor> page);

  /**
   * The project of the organization with that identifier, whatever its assignments; empty when the
   * organization has none. The read of an integration ({@code API-07}).
   */
  Optional<ProjectDetails> findInOrganization(TenantId tenantId, ProjectId projectId);

  /**
   * A project and the one fact the permission matrix needs about it for this reader.
   *
   * @param details the project
   * @param readerAssigned whether the reader takes part in it
   */
  record VisibleProject(ProjectDetails details, boolean readerAssigned) {}
}
