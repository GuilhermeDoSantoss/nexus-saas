package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
 * <p>Not exposed on the integration API ({@code /api/v1}): no machine-to-machine contract for
 * provisioning has been decided, and a service principal is linked to no person.
 */
public interface OrganizationAPI {

  String PATH = "/app/api/v1/organizations";
  String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

  @PostMapping(
      path = PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<OrganizationResponse> create(
      AuthenticatedIdentity creator,
      @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
      @Valid @RequestBody CreateOrganizationRequest request);
}
