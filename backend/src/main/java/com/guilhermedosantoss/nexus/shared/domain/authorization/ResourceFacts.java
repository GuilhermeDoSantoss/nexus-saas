package com.guilhermedosantoss.nexus.shared.domain.authorization;

import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Objects;
import java.util.Optional;

/**
 * What a use case verified about the resource an action targets, for the conditional cells of the
 * permission matrix ({@code ACC-01}).
 *
 * <p>The use case states facts, never conclusions: "this member is assigned to the project", "the
 * target's current role is ADMIN". The matrix turns them into a decision, so the rule ("a MANAGER
 * may update only projects it is assigned to", "an ADMIN never acts on an OWNER") lives in one
 * place. Each fact must come from the database, read in the tenant transaction of the operation;
 * never from the request.
 *
 * <p>An unknown fact is absent, and an absent fact never satisfies a condition: asking for a
 * conditional permission with {@link #none()} is denied. That is what keeps a conditional grant
 * from ever becoming an unconditional one by omission.
 */
public final class ResourceFacts {

  private static final ResourceFacts NONE = new ResourceFacts(null, null, null, null);

  private final Boolean assignedToProject;
  private final Boolean responsibleForTask;
  private final TenantRole targetRole;
  private final TenantRole grantedRole;

  private ResourceFacts(
      Boolean assignedToProject,
      Boolean responsibleForTask,
      TenantRole targetRole,
      TenantRole grantedRole) {
    this.assignedToProject = assignedToProject;
    this.responsibleForTask = responsibleForTask;
    this.targetRole = targetRole;
    this.grantedRole = grantedRole;
  }

  /** No fact about the resource: enough only for actions that no role receives conditionally. */
  public static ResourceFacts none() {
    return NONE;
  }

  /** A project, and whether the acting member is assigned to it. */
  public static ResourceFacts project(boolean assignedToProject) {
    return new ResourceFacts(assignedToProject, null, null, null);
  }

  /**
   * A task, whether the acting member is assigned to its project, and whether the member is the
   * person responsible for it.
   */
  public static ResourceFacts task(boolean assignedToProject, boolean responsibleForTask) {
    return new ResourceFacts(assignedToProject, responsibleForTask, null, null);
  }

  /** A member acted upon, by its current role. */
  public static ResourceFacts member(TenantRole targetRole) {
    return new ResourceFacts(null, null, Objects.requireNonNull(targetRole, "targetRole"), null);
  }

  /** A role change: the member's current role and the role it would receive. */
  public static ResourceFacts roleChange(TenantRole targetRole, TenantRole grantedRole) {
    return new ResourceFacts(
        null,
        null,
        Objects.requireNonNull(targetRole, "targetRole"),
        Objects.requireNonNull(grantedRole, "grantedRole"));
  }

  /** An invitation, by the role it grants. */
  public static ResourceFacts invitation(TenantRole grantedRole) {
    return new ResourceFacts(null, null, null, Objects.requireNonNull(grantedRole, "grantedRole"));
  }

  public Optional<Boolean> assignedToProject() {
    return Optional.ofNullable(assignedToProject);
  }

  public Optional<Boolean> responsibleForTask() {
    return Optional.ofNullable(responsibleForTask);
  }

  public Optional<TenantRole> targetRole() {
    return Optional.ofNullable(targetRole);
  }

  public Optional<TenantRole> grantedRole() {
    return Optional.ofNullable(grantedRole);
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof ResourceFacts that
        && Objects.equals(assignedToProject, that.assignedToProject)
        && Objects.equals(responsibleForTask, that.responsibleForTask)
        && targetRole == that.targetRole
        && grantedRole == that.grantedRole;
  }

  @Override
  public int hashCode() {
    return Objects.hash(assignedToProject, responsibleForTask, targetRole, grantedRole);
  }

  @Override
  public String toString() {
    return "ResourceFacts[assignedToProject="
        + assignedToProject
        + ", responsibleForTask="
        + responsibleForTask
        + ", targetRole="
        + targetRole
        + ", grantedRole="
        + grantedRole
        + "]";
  }
}
