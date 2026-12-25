package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import com.guilhermedosantoss.nexus.shared.domain.error.NexusException;

/**
 * The identity named as assignee does not take part in the project with an active membership
 * (FR-TSK-03): not a participant, revoked, unknown or malformed. Answered as {@code 422}; the
 * detail is constant.
 */
public final class TaskAssigneeNotParticipantException extends NexusException {

  private static final long serialVersionUID = 1L;

  /** Stable code of this failure; part of the public API contract. */
  public static final ErrorCode CODE = ErrorCode.of("task.assignee_not_participant");

  public TaskAssigneeNotParticipantException() {
    super(
        CODE,
        ErrorCategory.RULE_VIOLATION,
        "The assignee must be an active member who takes part in the project.");
  }
}
