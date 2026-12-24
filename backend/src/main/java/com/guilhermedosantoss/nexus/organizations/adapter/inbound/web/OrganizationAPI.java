package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * Organizations on the browser surface.
 *
 * <p>{@code POST /app/api/v1/organizations} creates an organization for the person of the session,
 * who becomes its OWNER, on the FREE plan. Contract:
 *
 * <ul>
 *   <li>{@code 201} with {@code Location} and the organization; a repeat with the same {@code
 *       Idempotency-Key} and body returns the same {@code 201}, without creating anything;
 *   <li>{@code 400} missing or malformed {@code Idempotency-Key} ({@code
 *       request.invalid_parameter}, {@code provisioning.invalid_idempotency_key}), invalid body
 *       ({@code request.validation_failed}, {@code organization.invalid_name}, {@code
 *       organization.invalid_slug});
 *   <li>{@code 401} without a session; {@code 403} without a valid CSRF token, or with a bearer
 *       token ({@code tenant.service_principal_not_linked});
 *   <li>{@code 409} slug already in use ({@code organization.slug_unavailable}) or key reused with
 *       another body ({@code provisioning.idempotency_key_reused});
 *   <li>{@code 503} database unavailable; nothing is created.
 * </ul>
 *
 * <p>The person's organizations ({@code ORG-03}):
 *
 * <ul>
 *   <li>{@code GET /app/api/v1/organizations} lists the organizations of the person of the session,
 *       with name, slug, status and the person's role; {@code 200} with an empty list when there is
 *       none. Revoked memberships are absent; suspended organizations are present with their
 *       status. No parameter can name another person.
 *   <li>{@code GET /app/api/v1/organizations/{tenantId}} reads one organization through the tenant
 *       resolver ({@code 404 tenant.not_found} without an active membership, {@code 403
 *       tenant.suspended} when suspended), with the caller's role and a strong {@code ETag} that
 *       names its version and that role ({@code "3.owner"}): the role is in the body, so a change
 *       of role changes the tag.
 *   <li>{@code PATCH /app/api/v1/organizations/{tenantId}} with {@code {"name": "..."}} and {@code
 *       If-Match} changes the display name. Refusals that do not depend on {@code If-Match} come
 *       first and ignore it (RFC 9110 section 13.2.1): OWNER only ({@code 403
 *       authorization.permission_denied}), {@code 409} or {@code 404} when the caller's role or
 *       membership changed during the request. Then the precondition: {@code 428
 *       request.precondition_required} without {@code If-Match} or with {@code *}; {@code 400
 *       request.invalid_precondition} when it is not valid {@code If-Match} syntax; {@code 412
 *       organization.version_mismatch} when no listed tag matches the current one; {@code 200} with
 *       the new {@code ETag}.
 * </ul>
 *
 * <p>There is no "switch organization" operation: the organization of every request is the one in
 * its route, authorized by the server for that request alone, so two browser tabs open on two
 * organizations never affect each other.
 *
 * <p>Not exposed on the integration API ({@code /api/v1}): no machine-to-machine contract for
 * provisioning or organization settings has been decided, and a service principal has no role
 * (ADR-016).
 */
public interface OrganizationAPI {

  String PATH = "/app/api/v1/organizations";
  String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
  String ORGANIZATION_PATH = PATH + "/{tenantId}";

  @PostMapping(
      path = PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationResponse> create(
      AuthenticatedIdentity creator,
      @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
      @Valid @RequestBody CreateOrganizationRequest request);

  @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  MyOrganizationsResponse listMine(AuthenticatedIdentity person);

  @GetMapping(path = ORGANIZATION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationDetailsResponse> get(TenantAccess access);

  @PatchMapping(
      path = ORGANIZATION_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationDetailsResponse> updateSettings(
      TenantAccess access,
      // Optional at binding on purpose: the use case answers its absence with 428, after the
      // checks that come first, instead of the framework answering 400 before any of them.
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
      @Valid @RequestBody UpdateOrganizationSettingsRequest request);
}
