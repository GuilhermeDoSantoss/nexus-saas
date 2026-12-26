package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectStatus;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A project as every member allowed to read it sees it (PRJ-02, PRJ-03). Nothing here depends on
 * who reads it, which is what lets its version alone be a strong validator ({@code API-04}); a
 * field that varies by reader (the caller's permissions, for example) would have to join the tag.
 *
 * <p>Deliberately absent: the creator and the assignments (participants are PRJ-05), and any count
 * or progress of tasks: tasks are read through their own routes (TSK-02).
 *
 * @param id the project's identifier
 * @param name the normalized name
 * @param description the normalized description, if any
 * @param status active or archived
 * @param version the stored version, published only as the {@code ETag}
 * @param createdAt the database's time of the creation
 * @param updatedAt the database's time of the last revision; equal to {@code createdAt} until then
 */
public record ProjectDetails(
    ProjectId id,
    String name,
    Optional<String> description,
    ProjectStatus status,
    long version,
    Instant createdAt,
    Instant updatedAt) {

  public ProjectDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(description, "description");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(createdAt, "createdAt");
    Objects.requireNonNull(updatedAt, "updatedAt");
  }
}
