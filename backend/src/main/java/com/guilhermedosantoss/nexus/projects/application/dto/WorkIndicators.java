package com.guilhermedosantoss.nexus.projects.application.dto;

/**
 * The numbers of the work a member may read in one organization ({@code WEB-05}), taken from one
 * snapshot.
 *
 * <p>The tasks counted are those of <em>active</em> projects only. An archived project is read-only
 * ({@code FR-PRJ-07}): a task left open or overdue in it can no longer be worked on, and counting
 * it would keep on the screen, forever, a warning nobody can resolve.
 *
 * @param activeProjects readable projects that are active
 * @param archivedProjects readable projects that are archived; tells an organization that never had
 *     a project from one that finished the ones it had
 * @param todo tasks in {@code TODO}
 * @param inProgress tasks in {@code IN_PROGRESS}
 * @param blocked tasks in {@code BLOCKED}
 * @param done tasks in {@code DONE}
 * @param canceled tasks in {@code CANCELED}; neither pending nor done
 * @param overdue open tasks whose due date is before the reader's day; they are also counted in
 *     their own status, so this is a part of the open ones and never an addition to them
 */
public record WorkIndicators(
    long activeProjects,
    long archivedProjects,
    long todo,
    long inProgress,
    long blocked,
    long done,
    long canceled,
    long overdue) {}
