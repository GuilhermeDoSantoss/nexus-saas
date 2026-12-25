package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import java.time.Instant;
import java.util.Objects;

/**
 * Position in the project list (PRJ-02, {@code API-02}): the creation time and the identifier of
 * the last project of the previous page. The list's total order is newest first, ties broken by the
 * identifier, so two projects created in the same microsecond never swap places between pages.
 *
 * <p>A position, never a permission: the scope is decided again on every page, so a cursor kept by
 * a member who lost access shows nothing it should no longer see.
 *
 * @param createdAt creation time of the last project shown, at the database's microsecond precision
 * @param id identifier of the last project shown
 */
public record ProjectCursor(Instant createdAt, ProjectId id) {

  public ProjectCursor {
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(id, "id");
  }
}
