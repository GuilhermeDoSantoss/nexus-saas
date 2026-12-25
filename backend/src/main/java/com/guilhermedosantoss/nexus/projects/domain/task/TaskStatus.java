package com.guilhermedosantoss.nexus.projects.domain.task;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The status of a task and the transitions between statuses, decided on 2026-12-25 ({@code
 * GOV-05}). A task is born {@link #TODO}. The progress of a task is its status: no other progress
 * field exists in an approved requirement.
 *
 * <pre>
 * TODO        → IN_PROGRESS, CANCELED
 * IN_PROGRESS → TODO, BLOCKED, DONE, CANCELED
 * BLOCKED     → IN_PROGRESS, DONE, CANCELED
 * DONE        → IN_PROGRESS            (reopening, the only way out of DONE)
 * CANCELED    → (terminal)
 * </pre>
 *
 * <p>The table is the single source of the rule; the database stores only the names (constraint
 * {@code tasks_status_valid}). Changing it changes what every role may do, so it is fixed by a test
 * of the 25 pairs.
 */
public enum TaskStatus {
  TODO,
  IN_PROGRESS,
  BLOCKED,
  DONE,
  CANCELED;

  private static final Map<TaskStatus, Set<TaskStatus>> NEXT = new EnumMap<>(TaskStatus.class);

  static {
    NEXT.put(TODO, EnumSet.of(IN_PROGRESS, CANCELED));
    NEXT.put(IN_PROGRESS, EnumSet.of(TODO, BLOCKED, DONE, CANCELED));
    NEXT.put(BLOCKED, EnumSet.of(IN_PROGRESS, DONE, CANCELED));
    NEXT.put(DONE, EnumSet.of(IN_PROGRESS));
    NEXT.put(CANCELED, EnumSet.noneOf(TaskStatus.class));
  }

  /**
   * Whether a task in this status may move to {@code next}. Staying in the same status is not a
   * transition and is never allowed here; callers treat it as no change.
   */
  public boolean allowsTransitionTo(TaskStatus next) {
    return NEXT.get(this).contains(next);
  }

  /**
   * Whether work on a task in this status is still open: {@link #TODO}, {@link #IN_PROGRESS} and
   * {@link #BLOCKED}. A member who can no longer hold tasks is unassigned from open tasks only; a
   * finished or canceled task keeps who did it (TSK-03).
   */
  public boolean isOpen() {
    return this == TODO || this == IN_PROGRESS || this == BLOCKED;
  }

  /** Whether no transition leaves this status. */
  public boolean isTerminal() {
    return NEXT.get(this).isEmpty();
  }
}
