package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * Members of an organization on the browser surface ({@code ACC-02}).
 *
 * <p>Every route names the organization in {@code {tenantId}} and receives a {@link TenantAccess}
 * resolved for the person of the session ({@code ISO-06}): no membership, or a revoked one, is
 * {@code 404 tenant.not_found} before anything here runs; a suspended organization is {@code 403
 * tenant.suspended}. Without a session the answer is {@code 401}; a write without the CSRF token is
 * {@code 403 auth.csrf_rejected}.
 *
 * <ul>
 *   <li>{@code GET .../members} lists with role and status (OWNER, ADMIN, MANAGER). {@code
 *       status=ACTIVE} (default) or {@code REVOKED} for the removal history.
 *   <li>{@code GET .../collaborators} lists the active members by identifier only (every role but
 *       VIEWER).
 *   <li>{@code PATCH .../members/{identityId}} with {@code {"role": "..."}} changes the role;
 *       {@code 200} with the member, also when the role was already the requested one.
 *   <li>{@code DELETE .../members/{identityId}} removes the member: {@code 204}; the membership is
 *       revoked and kept as history.
 * </ul>
 *
 * <p>Lists are paged: {@code limit} from 1 to 100 (default 50) and the opaque {@code cursor} of the
 * previous page's {@code nextCursor}, which is {@code null} on the last page. Errors: {@code 400}
 * invalid {@code limit}, {@code status}, {@code cursor}, member identifier or role; {@code 403
 * authorization.permission_denied} when the role does not allow the action on that member; {@code
 * 404 organization.member_not_found}; {@code 409 organization.last_owner}, {@code
 * organization.membership_already_revoked} or {@code organization.membership_changed_concurrently};
 * {@code 503} when the database is unavailable or a concurrent change held the rows too long, with
 * nothing changed.
 *
 * <p>Not exposed on the integration API ({@code /api/v1}): member administration is for people; a
 * service principal has no role (ADR-016).
 */
public interface MemberAPI {

  String MEMBERS_PATH = "/app/api/v1/organizations/{tenantId}/members";
  String MEMBER_PATH = MEMBERS_PATH + "/{identityId}";
  String COLLABORATORS_PATH = "/app/api/v1/organizations/{tenantId}/collaborators";

  @GetMapping(path = MEMBERS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  MemberPageResponse listMembers(
      TenantAccess access,
      @RequestParam(name = "status", defaultValue = "ACTIVE") MemberStatusParameter status,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @GetMapping(path = COLLABORATORS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  CollaboratorPageResponse listCollaborators(
      TenantAccess access,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @PatchMapping(
      path = MEMBER_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ChangedMemberResponse changeRole(
      TenantAccess access,
      @PathVariable("identityId") String identityId,
      @Valid @RequestBody ChangeMemberRoleRequest request);

  @DeleteMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(TenantAccess access, @PathVariable("identityId") String identityId);
}
