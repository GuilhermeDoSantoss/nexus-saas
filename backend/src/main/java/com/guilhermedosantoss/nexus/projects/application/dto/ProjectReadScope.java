package com.guilhermedosantoss.nexus.projects.application.dto;

/**
 * Which projects of the organization a member may read, as the permission matrix decided it ({@code
 * PROJECT_READ}, N4). The use case derives it from the matrix; the persistence adapter only
 * translates it into a predicate of the same query that pages, so a page is cut from readable
 * projects and never filtered afterwards.
 */
public enum ProjectReadScope {

  /** Every project of the organization: the matrix allows reading without any fact. */
  ORGANIZATION,

  /** Only the projects the member is assigned to: the matrix allows reading on that fact alone. */
  ASSIGNED
}
