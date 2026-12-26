package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * One page of a project's members (PRJ-05): {@code {"items": [{"identityId", "assignedAt"}],
 * "nextCursor"}}; {@code nextCursor} is {@code null} on the last page.
 */
public record ProjectMemberPageResponse(List<Item> items, String nextCursor) {

  /** One assigned member: who and since when. */
  /** One participant of the project. */
  @Schema(name = "ProjectMember")
  public record Item(String identityId, Instant assignedAt) {}

  static ProjectMemberPageResponse of(
      KeysetSlice<ProjectMember> page, TenantId tenantId, ProjectId projectId) {
    return new ProjectMemberPageResponse(
        page.items().stream()
            .map(member -> new Item(member.identityId().toString(), member.assignedAt()))
            .toList(),
        page.continueAfter(ProjectMember::identityId)
            .map(last -> ProjectMemberCursorCodec.encode(last, tenantId, projectId))
            .orElse(null));
  }
}
