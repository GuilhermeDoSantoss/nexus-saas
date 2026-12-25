package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.util.Optional;

/**
 * Turns the permission matrix's answer for {@code PROJECT_READ} into the scope of a list (PRJ-02).
 *
 * <p>The matrix is asked, never re-stated: a role that may read a project it is not assigned to
 * reads the whole organization; a role that may read only with the assignment fact reads its
 * assigned projects; any other role reads nothing. No role name appears here or in SQL, so a change
 * of the matrix (a new role, a condition removed) changes the list without touching this module.
 */
final class ProjectReadScopes {

  private ProjectReadScopes() {}

  /** The scope of {@code access}, or empty when the matrix lets it read no project at all. */
  static Optional<ProjectReadScope> of(PermissionGuard guard, TenantAccess access) {
    if (guard.decide(access, Permission.PROJECT_READ, ResourceFacts.project(false)).allowed()) {
      return Optional.of(ProjectReadScope.ORGANIZATION);
    }
    if (guard.decide(access, Permission.PROJECT_READ, ResourceFacts.project(true)).allowed()) {
      return Optional.of(ProjectReadScope.ASSIGNED);
    }
    return Optional.empty();
  }
}
