package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;

/**
 * A project as the browser sees it after creating it. The body is the same for every member who may
 * read the project, so its version alone is a correct strong validator ({@code ETag}); a field that
 * varies by caller would have to join the tag (API-04). The version travels only as the {@code
 * ETag} header.
 *
 * @param id the server-generated identifier
 * @param name the normalized name
 * @param description the normalized description, or {@code null} when there is none
 * @param status {@code ACTIVE} at creation
 * @param createdAt the database's time of the creation, ISO 8601 in UTC
 */
public record ProjectResponse(
    String id, String name, String description, String status, String createdAt) {

  static ProjectResponse of(CreatedProject project) {
    return new ProjectResponse(
        project.id().toString(),
        project.name(),
        project.description().orElse(null),
        project.status().name(),
        project.createdAt().toString());
  }
}
