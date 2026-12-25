package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * No project the caller may read has this identifier in the organization of the route (FR-PRJ-04).
 *
 * <p>One answer for three situations on purpose: the project does not exist, belongs to another
 * organization (Row-Level Security hides it), or exists but the caller is not allowed to see it
 * (MANAGER, MEMBER or VIEWER not assigned to it). Telling them apart would confirm that a project
 * exists to someone who must not know (ADR-005). Answered as {@code 404}; the detail is constant.
 */
public final class ProjectNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.not_found");

  public ProjectNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The project was not found.");
  }
}
