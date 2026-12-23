package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * HTTP contract of an organization's invitations ({@code ACC-03}), on the browser session chain
 * (BFF cookie and CSRF for the changes).
 *
 * <p>The organization comes from the path and is resolved against the caller's active membership
 * before any of these methods runs ({@code ISO-06}); the permission is decided by the use case.
 *
 * <ul>
 *   <li>{@code POST}: OWNER, or ADMIN for any role but OWNER. {@code 201} with {@code Location},
 *       the token once and {@code Cache-Control: no-store}.
 *   <li>{@code GET}: OWNER and ADMIN ({@code GOV-29}); never the token or its hash; the status is
 *       the effective one at the time of the read.
 *   <li>{@code DELETE}: OWNER, or ADMIN for any invitation but an OWNER one. {@code 204}.
 *   <li>{@code POST /app/api/v1/invitations/accept} ({@code ACC-04}): the signed-in recipient,
 *       proved by the address the identity provider verified, with the token in the body. {@code
 *       200} with the organization and the role. Not tenant-scoped: the organization is the
 *       invitation's, never the caller's choice. Never a {@code GET}: opening a link, a preview or
 *       an automatic navigation consumes nothing.
 * </ul>
 */
public interface InvitationAPI {

  String INVITATIONS_PATH = "/app/api/v1/organizations/{tenantId}/invitations";
  String INVITATION_PATH = INVITATIONS_PATH + "/{invitationId}";
  String ACCEPT_PATH = "/app/api/v1/invitations/accept";

  @PostMapping(
      path = INVITATIONS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<CreatedInvitationResponse> create(
      TenantAccess access, @Valid @RequestBody CreateInvitationRequest request);

  @GetMapping(path = INVITATIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  InvitationPageResponse list(
      TenantAccess access,
      @RequestParam(name = "limit", defaultValue = "50") @Min(1) @Max(100) int limit,
      @RequestParam(name = "cursor", required = false) String cursor);

  @PostMapping(
      path = ACCEPT_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  AcceptedInvitationResponse accept(
      AuthenticatedIdentity acceptor,
      ProviderEmail email,
      @Valid @RequestBody AcceptInvitationRequest request);

  @DeleteMapping(path = INVITATION_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void revoke(TenantAccess access, @PathVariable("invitationId") String invitationId);
}
