package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The assignee takes part in the project but its role cannot hold tasks (TSK-03, {@code
 * TASK_HOLD_ASSIGNMENT}): a VIEWER. Refused when assigning a task and when reopening a finished
 * task whose assignee became a VIEWER meanwhile; the caller chooses another assignee or none in the
 * same request. Answered as {@code 422}; the detail is constant.
 */
public final class TaskAssigneeNotEligibleException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.assignee_not_eligible");

  public TaskAssigneeNotEligibleException() {
    super(
        CODE,
        ErrorCategory.RULE_VIOLATION,
        "The assignee's role cannot hold tasks; choose another assignee or none.");
  }
}
