package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.port.ProjectQueries;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;

/**
 * What the integration reads of the API ({@code API-07}) have in common, and why they need no
 * matrix decision.
 *
 * <p>The scope of the operation ({@code projects:read} or {@code tasks:read}) is required by the
 * security chain from a closed catalog; the organization is resolved against the principal's active
 * link, at this request, by the integration access resolver, which also refuses a suspended
 * organization. An integration has no role: it acts for the organization and reads all of it, as
 * OWNER and ADMIN do. Every read runs through the read-only integration transaction, over the same
 * queries the browser API pages with ({@code API-02}), so a partner and a person see the same
 * projects in the same order under the same cursor rules.
 */
final class IntegrationProjectReading {

  private IntegrationProjectReading() {}

  /**
   * Requires the project to exist in the organization before its tasks are read, so a task route
   * answers {@code project.not_found} for a project of another organization, as the browser API
   * does. Must run inside the read transaction that then reads the tasks.
   */
  static void requireProject(ProjectQueries projects, TenantId tenantId, ProjectId projectId) {
    projects.findInOrganization(tenantId, projectId).orElseThrow(ProjectNotFoundException::new);
  }
}
