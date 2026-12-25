package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A project as stored by its creation: what the domain decided and what the database assigned.
 *
 * @param id the server-generated identifier
 * @param name the normalized name
 * @param description the normalized description, if any
 * @param status the status the database stored (always active at creation)
 * @param version the version the database assigned (0 at creation)
 * @param createdAt the database's time of the creating transaction
 */
public record CreatedProject(
    ProjectId id,
    String name,
    Optional<String> description,
    ProjectStatus status,
    long version,
    Instant createdAt) {

  public CreatedProject {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
  }
}
