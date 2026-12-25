package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectPage;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * One page of the projects the caller may read, newest first, and the cursor of the next page or
 * {@code null} on the last one. Items carry no version: a change starts from reading the project,
 * whose {@code ETag} names it.
 */
public record ProjectPageResponse(List<ProjectResponse> items, String nextCursor) {

  static ProjectPageResponse of(ProjectPage page, TenantId tenantId) {
    return new ProjectPageResponse(
        page.projects().stream().map(ProjectResponse::of).toList(),
        page.continueAfter()
            .map(position -> ProjectCursorCodec.encode(position, tenantId))
            .orElse(null));
  }
}
