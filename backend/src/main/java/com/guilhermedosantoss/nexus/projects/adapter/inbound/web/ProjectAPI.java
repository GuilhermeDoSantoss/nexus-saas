package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Projects of an organization, browser API ({@code PRJ-01}).
 *
 * <p>{@code POST /app/api/v1/organizations/{tenantId}/projects} with {@code {"name": "...",
 * "description": "..."}} creates a project within the plan's quota. Session and CSRF token are
 * required; the organization comes from the route through the tenant resolver.
 *
 * <ul>
 *   <li>{@code 201} with the project, a {@code Location} naming it and an {@code ETag} naming its
 *       version. The route of that location answers when reading a project exists ({@code PRJ-02});
 *       until then it is the stable address of the new project, not a readable resource.
 *   <li>{@code 400 project.invalid_name}, {@code project.invalid_description} or {@code
 *       request.validation_failed};
 *   <li>{@code 401} without a session; {@code 403} without a valid CSRF token or with a bearer
 *       token; {@code 403 authorization.permission_denied} for MEMBER and VIEWER, or a role lost
 *       during the request; {@code 403 tenant.suspended}; {@code 404 tenant.not_found} without an
 *       active membership, including one revoked during the request;
 *   <li>{@code 409 entitlements.quota_exceeded} at the plan's limit of active projects; nothing is
 *       created;
 *   <li>{@code 503} when the organization's quota stays locked past the bound, or the database is
 *       unavailable; nothing is created and the request can be repeated.
 * </ul>
 *
 * <p>Not exposed on the integration API ({@code /api/v1}): no machine-to-machine contract or scope
 * for projects has been decided (GOV-05 Q7), so a service principal creates nothing.
 */
public interface ProjectAPI {

  String PROJECTS_PATH = "/app/api/v1/organizations/{tenantId}/projects";

  @PostMapping(
      path = PROJECTS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> create(
      TenantAccess access, @Valid @RequestBody CreateProjectRequest request);
}
