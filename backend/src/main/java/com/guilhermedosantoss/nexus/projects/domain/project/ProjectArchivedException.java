package com.guilhermedosantoss.nexus.projects.domain.project;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * A change was asked of an archived project, which is read-only (FR-PRJ-08): it stays readable,
 * keeps its history and frees its slot of the quota, but its details no longer change.
 *
 * <p>Answered as {@code 409 Conflict}: the request is well formed and allowed to the caller, but
 * the project's state does not accept it.
 */
public final class ProjectArchivedException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.archived");

  /** Only {@link Project} decides this. */
  ProjectArchivedException() {
    super(CODE, ErrorCategory.CONFLICT, "The project is archived and can no longer be changed.");
  }
}
