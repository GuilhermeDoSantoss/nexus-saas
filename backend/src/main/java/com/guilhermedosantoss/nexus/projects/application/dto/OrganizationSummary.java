package com.guilhermedosantoss.nexus.projects.application.dto;

import java.util.Objects;
import java.util.OptionalLong;

/**
 * The summary of an organization as one member may see it ({@code WEB-05}).
 *
 * @param scope which projects the numbers cover: all of the organization's, or only the ones the
 *     member takes part in. Whoever shows the numbers must say it, or a member would read "2 active
 *     projects" as the size of the organization
 * @param work the projects and tasks inside that scope
 * @param activeMembers how many active members the organization has; empty when the caller's role
 *     may not see the collaborators, which is not the same as zero
 */
public record OrganizationSummary(
    ProjectReadScope scope, WorkIndicators work, OptionalLong activeMembers) {

  public OrganizationSummary {
    Objects.requireNonNull(scope, "scope");
    Objects.requireNonNull(work, "work");
    Objects.requireNonNull(activeMembers, "activeMembers");
  }
}
