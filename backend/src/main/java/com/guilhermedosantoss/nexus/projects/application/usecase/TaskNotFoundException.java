package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * No task of a project the caller may read has this identifier in the project of the route: it does
 * not exist or belongs to another project or organization. One answer for all, so the route
 * confirms nothing; answered as {@code 404}. A project hidden from the caller never gets this far:
 * it answers {@code ProjectNotFoundException} before any task is looked up.
 */
public final class TaskNotFoundException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.not_found");

  public TaskNotFoundException() {
    super(CODE, ErrorCategory.NOT_FOUND, "The task was not found.");
  }
}
