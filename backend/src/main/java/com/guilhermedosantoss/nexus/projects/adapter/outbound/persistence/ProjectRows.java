package com.guilhermedosantoss.nexus.projects.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the columns every project statement of this package returns, in one place, so the list, the
 * single read and the change all build a project the same way.
 *
 * <p>Values come from rows the constraints of {@code projects} already accepted; an unknown status
 * fails instead of being guessed.
 */
final class ProjectRows {

  /** The columns, qualified by the alias {@code p}, in the order every statement selects them. */
  static final String COLUMNS =
      "p.id, p.name, p.description, p.status, p.version, p.created_at, p.updated_at";

  private ProjectRows() {}

  static ProjectDetails details(ResultSet row) throws SQLException {
    return new ProjectDetails(
        new ProjectId(row.getObject("id", UUID.class)),
        row.getString("name"),
        Optional.ofNullable(row.getString("description")),
        status(row.getString("status")),
        row.getLong("version"),
        instant(row, "created_at"),
        instant(row, "updated_at"));
  }

  static Instant instant(ResultSet row, String column) throws SQLException {
    return row.getObject(column, OffsetDateTime.class).toInstant();
  }

  // Unreachable default while projects_status_valid holds; failing is the safe answer otherwise.
  static ProjectStatus status(String stored) {
    return switch (stored) {
      case "ACTIVE" -> ProjectStatus.ACTIVE;
      case "ARCHIVED" -> ProjectStatus.ARCHIVED;
      default -> throw new IllegalStateException("Unknown project status: " + stored);
    };
  }
}
