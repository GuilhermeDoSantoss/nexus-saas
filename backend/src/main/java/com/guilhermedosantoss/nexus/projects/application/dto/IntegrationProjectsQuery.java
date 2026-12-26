package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.IntegrationAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import java.util.Objects;

/**
 * A page of the organization's projects, asked by an integration ({@code API-07}).
 *
 * @param access the organization resolved for the service principal; never built from client input
 * @param page where to continue and how many projects to return
 */
public record IntegrationProjectsQuery(IntegrationAccess access, PageRequest<ProjectCursor> page) {

  public IntegrationProjectsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
