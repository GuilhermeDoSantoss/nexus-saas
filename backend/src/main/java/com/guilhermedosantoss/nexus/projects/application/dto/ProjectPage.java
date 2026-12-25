package com.guilhermedosantoss.nexus.projects.application.dto;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of the projects a member may read, newest first, and where the next page starts.
 *
 * @param projects the page, at most the requested size
 * @param continueAfter the position after the last project shown; empty on the last page
 */
public record ProjectPage(List<ProjectDetails> projects, Optional<ProjectCursor> continueAfter) {

  public ProjectPage {
    projects = List.copyOf(Objects.requireNonNull(projects, "projects"));
    Objects.requireNonNull(continueAfter, "continueAfter");
  }
}
