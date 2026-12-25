package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A request for one page of the projects the caller may read (PRJ-02).
 *
 * @param access the caller's resolved access; never built from client input
 * @param page where to continue and how many projects to return
 */
public record ListProjectsQuery(TenantAccess access, PageRequest<ProjectCursor> page) {

  public ListProjectsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
