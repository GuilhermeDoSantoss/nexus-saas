package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import java.util.Objects;

/**
 * One project of the organization, asked by an integration ({@code API-07}).
 *
 * @param access the organization resolved for the service principal; never built from client input
 * @param projectId the project named by the route
 */
public record IntegrationProjectQuery(IntegrationAccess access, ProjectId projectId) {

  public IntegrationProjectQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(projectId, "projectId");
  }
}
