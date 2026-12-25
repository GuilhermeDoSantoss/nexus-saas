package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectDetails;

/**
 * A project as the browser sees it: after creating it, in a list, when reading it and after
 * changing it. The body is the same for every member who may read the project (no role, permission
 * or assignment of the caller appears), so its version alone is a correct strong validator ({@code
 * ETag}); a field that varies by caller would have to join the tag (API-04). The version travels
 * only as the {@code ETag} header.
 *
 * @param id the server-generated identifier
 * @param name the normalized name
 * @param description the normalized description, or {@code null} when there is none
 * @param status {@code ACTIVE} or {@code ARCHIVED}
 * @param createdAt the database's time of the creation, ISO 8601 in UTC
 * @param updatedAt the database's time of the last change, ISO 8601 in UTC; equal to {@code
 *     createdAt} until the first change
 */
public record ProjectResponse(
    String id, String name, String description, String status, String createdAt, String updatedAt) {

  // A new project's two times are the same column default of the same transaction.
  static ProjectResponse of(CreatedProject project) {
    return new ProjectResponse(
        project.id().toString(),
        project.name(),
        project.description().orElse(null),
        project.status().name(),
        project.createdAt().toString(),
        project.createdAt().toString());
  }

  static ProjectResponse of(ProjectDetails project) {
    return new ProjectResponse(
        project.id().toString(),
        project.name(),
        project.description().orElse(null),
        project.status().name(),
        project.createdAt().toString(),
        project.updatedAt().toString());
  }
}
