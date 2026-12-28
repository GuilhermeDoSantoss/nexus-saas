package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;

/**
 * The summary of an organization as the browser API shows it ({@code WEB-05}). Only numbers: no
 * name, identifier or date of a project, a task or a person.
 *
 * <p>{@code scope} says what the projects and tasks cover: {@code ORGANIZATION} for all of them,
 * {@code ASSIGNED} for the ones the caller takes part in. {@code activeMembers} is {@code null} for
 * a role that may not see the collaborators, never zero.
 */
public record OrganizationSummaryResponse(
    String scope, ProjectCounts projects, TaskCounts tasks, Long activeMembers) {

  /** The projects in the scope, by status. */
  public record ProjectCounts(long active, long archived) {}

  /**
   * The tasks of the active projects in the scope, by status. {@code overdue} is a part of the open
   * ones ({@code todo}, {@code inProgress} and {@code blocked}), not an addition to them.
   */
  public record TaskCounts(
      long todo, long inProgress, long blocked, long done, long canceled, long overdue) {}

  static OrganizationSummaryResponse of(OrganizationSummary summary) {
    WorkIndicators work = summary.work();
    return new OrganizationSummaryResponse(
        summary.scope().name(),
        new ProjectCounts(work.activeProjects(), work.archivedProjects()),
        new TaskCounts(
            work.todo(),
            work.inProgress(),
            work.blocked(),
            work.done(),
            work.canceled(),
            work.overdue()),
        summary.activeMembers().isPresent() ? summary.activeMembers().getAsLong() : null);
  }
}
