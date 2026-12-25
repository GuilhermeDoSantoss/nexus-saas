package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * The members assigned to projects ({@code project_members}, PRJ-05).
 *
 * <p>Every method runs inside a tenant transaction of {@code tenantId} and fails outside one; the
 * writes need the read-write one. <b>Locking contract:</b> a writer has locked the target's
 * membership (for share, or for update when it ends it) before writing, and, except for the end of
 * a membership, the project row first. The membership lock is what keeps an assignment from being
 * recorded for a membership that is being revoked, and the reverse.
 */
public interface ProjectAssignments {

  /**
   * Records the assignment; nothing happens if it already exists.
   *
   * @return {@code true} if it was recorded now
   */
  boolean assign(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Removes the assignment; nothing happens if there is none.
   *
   * @return {@code true} if one was removed
   */
  boolean unassign(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Removes every assignment of {@code member} in the organization, archived projects included:
   * what remains of a membership that ended.
   *
   * @return the projects it was assigned to, in identifier order
   */
  List<ProjectId> unassignEverywhere(TenantId tenantId, IdentityId member);

  /**
   * Whether {@code member} takes part in the project. Stable until commit when the caller holds the
   * project's lock and the member's membership lock, as every writer of assignments takes them
   * (ADR-006).
   */
  boolean isParticipant(TenantId tenantId, ProjectId projectId, IdentityId member);

  /**
   * Up to {@link PageRequest#rowsToRead()} members of the project, in identity order, strictly
   * after the page's position.
   */
  List<ProjectMember> members(TenantId tenantId, ProjectId projectId, PageRequest<IdentityId> page);
}
