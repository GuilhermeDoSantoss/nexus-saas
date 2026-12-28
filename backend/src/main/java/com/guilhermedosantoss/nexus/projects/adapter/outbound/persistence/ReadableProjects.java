package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;

/**
 * The visibility of projects as SQL, in one place, for every statement that reads more than one
 * project: the list ({@code PRJ-02}) and the indicators of the summary ({@code WEB-05}). Both use
 * the same text, so a number can never count a project the list would hide.
 *
 * <p>The scope itself is decided by the application from the permission matrix; this class only
 * translates it and knows no role.
 */
final class ReadableProjects {

  /**
   * Limits the projects of alias {@code p} to the ones the member {@code :reader} is assigned to,
   * through the primary key {@code (tenant_id, project_id, identity_id)} or the index by identity.
   * Starts with a space: fragments are appended to one another.
   */
  private static final String ASSIGNED_TO_READER =
      " and exists (select 1 from public.project_members pm"
          + " where pm.tenant_id = p.tenant_id"
          + " and pm.project_id = p.id"
          + " and pm.identity_id = :reader)";

  private ReadableProjects() {}

  /**
   * The predicate of {@code scope}, to append to a condition on {@code public.projects p}. It names
   * the parameter {@code :reader} only for {@link ProjectReadScope#ASSIGNED}.
   */
  static String predicate(ProjectReadScope scope) {
    return switch (scope) {
      case ORGANIZATION -> "";
      case ASSIGNED -> ASSIGNED_TO_READER;
    };
  }
}
