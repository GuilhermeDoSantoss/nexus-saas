package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Projects of an organization, browser API ({@code PRJ-01} to {@code PRJ-05}). Session required;
 * the organization comes from the route through the tenant resolver. Answers common to every route:
 * {@code 401} without a session; {@code 403 tenant.suspended}; {@code 404 tenant.not_found} without
 * an active membership; a bearer token is not a session.
 *
 * <p><b>Create</b>: {@code POST .../projects} with {@code {"name": "...", "description": "..."}},
 * CSRF token required.
 *
 * <ul>
 *   <li>{@code 201} with the project, a {@code Location} naming it and an {@code ETag} naming its
 *       version;
 *   <li>{@code 400 project.invalid_name}, {@code project.invalid_description} or {@code
 *       request.validation_failed}; {@code 403} without a valid CSRF token; {@code 403
 *       authorization.permission_denied} for MEMBER and VIEWER, or a role lost during the request;
 *       {@code 404 tenant.not_found} also for a membership revoked during the request;
 *   <li>{@code 409 entitlements.quota_exceeded} at the plan's limit of active projects; nothing is
 *       created;
 *   <li>{@code 503} when the organization's quota stays locked past the bound, or the database is
 *       unavailable; nothing is created and the request can be repeated.
 * </ul>
 *
 * <p><b>List</b>: {@code GET .../projects?limit=50&cursor=...}, newest first, ties by identifier.
 * OWNER and ADMIN see every project; MANAGER, MEMBER and VIEWER see the projects they are assigned
 * to (FR-PRJ-03). {@code limit} 1 to 100 (default 50), otherwise {@code 400
 * request.validation_failed}; a cursor this API did not issue for this organization: {@code 400
 * project.invalid_cursor}.
 *
 * <p><b>Read</b>: {@code GET .../projects/{projectId}}: {@code 200} with the project and its {@code
 * ETag}. A project that does not exist, is of another organization, or is not visible to the caller
 * answers {@code 404 project.not_found}, the same in the three cases (FR-PRJ-04).
 *
 * <p><b>Change</b>: {@code PATCH .../projects/{projectId}} with {@code If-Match} and any of {@code
 * {"name": "...", "description": "..."}} (see {@link UpdateProjectRequest}), CSRF token required.
 * OWNER and ADMIN change any project, a MANAGER the projects it is assigned to (FR-PRJ-05).
 *
 * <ul>
 *   <li>{@code 200} with the project as stored and its new {@code ETag}; a change that alters
 *       nothing answers the current project and moves no version;
 *   <li>{@code 400} as for create, or {@code request.invalid_precondition} for malformed {@code
 *       If-Match}; {@code 403 authorization.permission_denied} for MEMBER and VIEWER, or for a
 *       member who may read the project but not change it after a role change; {@code 404
 *       project.not_found} as for read, including a MANAGER not assigned to it;
 *   <li>{@code 409 project.archived}; {@code 412 project.version_mismatch} when {@code If-Match}
 *       names no current version; {@code 428 request.precondition_required} without {@code
 *       If-Match} or with {@code *};
 *   <li>{@code 503} when the project stays locked by another change past the bound.
 * </ul>
 *
 * <p><b>Archive</b>: {@code DELETE .../projects/{projectId}} with {@code If-Match}, CSRF token
 * required. Nothing is deleted: the project becomes {@code ARCHIVED}, stays readable and listed,
 * accepts no further change, and its slot of the plan's quota is returned, in one transaction. Same
 * callers as a change (FR-PRJ-07).
 *
 * <ul>
 *   <li>{@code 204} archived, or already archived and the tag current: nothing more happens, no
 *       slot is returned twice;
 *   <li>{@code 403}, {@code 404}, {@code 428}, {@code 400} and {@code 412} as for a change; a
 *       repetition with the tag of the version before the archiving answers {@code 412};
 *   <li>{@code 503} when the organization's quota or the project stays locked past the bound.
 * </ul>
 *
 * <p><b>Members</b> (PRJ-05). {@code GET .../projects/{projectId}/members?limit=50&cursor=...}: the
 * assigned members in identity order, for whoever reads the project ({@code 404 project.not_found}
 * otherwise, as for reading it); an archived project lists its members. {@code PUT
 * .../members/{identityId}} assigns and {@code DELETE .../members/{identityId}} removes, both with
 * the CSRF token, both idempotent and answering {@code 204}: assigning someone already assigned or
 * removing an assignment that does not exist changes nothing. OWNER, ADMIN and an assigned MANAGER
 * manage members (FR-PRJ-06); MEMBER and VIEWER get {@code 403}; an unassigned MANAGER {@code 404
 * project.not_found}; an archived project {@code 409 project.archived}; assigning an identity with
 * no active membership in this organization {@code 404 project.member_not_found}. No {@code
 * If-Match}: an assignment is a member of a set, recorded or removed, never versioned, and changing
 * it does not change the project's version or {@code ETag}.
 *
 * <p>Not exposed on the integration API ({@code /api/v1}): no machine-to-machine contract or scope
 * for projects has been decided (GOV-05 Q7).
 */
public interface ProjectAPI {

  String PROJECTS_PATH = "/app/api/v1/organizations/{tenantId}/projects";

  String PROJECT_PATH = PROJECTS_PATH + "/{projectId}";

  String MEMBERS_PATH = PROJECT_PATH + "/members";

  String MEMBER_PATH = MEMBERS_PATH + "/{identityId}";

  @PostMapping(
      path = PROJECTS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> create(
      TenantAccess access, @Valid @RequestBody CreateProjectRequest request);

  @GetMapping(path = PROJECTS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectPageResponse list(
      TenantAccess access,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @GetMapping(path = PROJECT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> get(
      TenantAccess access, @PathVariable("projectId") String projectId);

  @PatchMapping(
      path = PROJECT_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProjectResponse> update(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
      @Valid @RequestBody UpdateProjectRequest request);

  @DeleteMapping(path = PROJECT_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void archive(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch);

  @GetMapping(path = MEMBERS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ProjectMemberPageResponse listMembers(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @PutMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void assignMember(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("identityId") String identityId);

  @DeleteMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void unassignMember(
      TenantAccess access,
      @PathVariable("projectId") String projectId,
      @PathVariable("identityId") String identityId);
}
