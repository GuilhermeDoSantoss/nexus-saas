package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The identity named to be assigned to a project is not an active member of the organization
 * (FR-PRJ-06, invariant I7): unknown, revoked, or a member of another organization only. One answer
 * for the three, so the route confirms nothing about people outside the organization. Answered as
 * {@code 404}; the detail is constant.
 */
public final class ProjectMemberNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("project.member_not_found");

  public ProjectMemberNotFoundException() {
    super(
        CODE, ErrorCategory.NOT_FOUND, "No active member of this organization has that identity.");
  }
}
