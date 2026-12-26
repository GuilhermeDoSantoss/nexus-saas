package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.ProviderEmail;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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

  @Tag(name = "Convites")
  @Operation(
      operationId = "createInvitation",
      summary = "Convidar por e-mail",
      description =
          "OWNER convida para qualquer papel; ADMIN para qualquer papel exceto OWNER. O token vem"
              + " uma única vez nesta resposta (`no-store`) e nunca mais é mostrado.")
  @ApiResponse(
      responseCode = "201",
      description = "Convite criado",
      headers =
          @Header(
              name = "Location",
              description = "URL do recurso criado",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = CreatedInvitationResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "6e7f8a9b-0c1d-4e2f-9a3b-4c5d6e7f8a9b", "email": "carla.dias@example.com", "role": "MEMBER", "status": "PENDING", "createdAt": "2026-12-26T14:10:00Z", "expiresAt": "2027-01-02T14:10:00Z", "token": "exemplo-de-token-de-uso-unico"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"invitation.invalid_email", "organization.invalid_member_role"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(
      status = 409,
      codes = {"invitation.already_pending", "organization.membership_changed_concurrently"})
  @PostMapping(
      path = INVITATIONS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<CreatedInvitationResponse> create(
      TenantAccess access, @Valid @RequestBody CreateInvitationRequest request);

  @Tag(name = "Convites")
  @Operation(
      operationId = "listInvitations",
      summary = "Listar convites",
      description =
          "Convites da organização para OWNER e ADMIN, com o status efetivo no momento da leitura."
              + " Nunca o token nem seu hash.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de convites",
      content =
          @Content(
              schema = @Schema(implementation = InvitationPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "6e7f8a9b-0c1d-4e2f-9a3b-4c5d6e7f8a9b", "email": "carla.dias@example.com", "role": "MEMBER", "status": "PENDING", "invitedBy": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "createdAt": "2026-12-26T14:10:00Z", "expiresAt": "2027-01-02T14:10:00Z"}], "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "invitation.invalid_cursor")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = INVITATIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  InvitationPageResponse list(
      TenantAccess access,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Convites")
  @Operation(
      operationId = "acceptInvitation",
      summary = "Aceitar convite",
      description =
          "A pessoa da sessão aceita com o token no corpo, provada pelo e-mail que o provedor de"
              + " identidade verificou. A organização é a do convite, nunca escolhida pelo cliente."
              + " Nunca um `GET`: abrir um link não consome o convite.")
  @ApiResponse(
      responseCode = "200",
      description = "Convite aceito",
      content =
          @Content(
              schema = @Schema(implementation = AcceptedInvitationResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"organizationId": "7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d", "role": "MEMBER"}
                          """)))
  @ProblemResponse(
      status = 403,
      codes = {"invitation.recipient_unverified", "tenant.suspended"})
  @ProblemResponse(status = 404, codes = "invitation.not_found")
  @ProblemResponse(
      status = 409,
      codes = {
        "invitation.not_pending",
        "invitation.already_member",
        "invitation.inviter_not_authorized",
        "organization.membership_already_exists"
      })
  @PostMapping(
      path = ACCEPT_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  AcceptedInvitationResponse accept(
      AuthenticatedIdentity acceptor,
      ProviderEmail email,
      @Valid @RequestBody AcceptInvitationRequest request);

  @Tag(name = "Convites")
  @Operation(
      operationId = "revokeInvitation",
      summary = "Revogar convite",
      description = "OWNER revoga qualquer convite; ADMIN, qualquer um que não seja para OWNER.")
  @ApiResponse(responseCode = "204", description = "Convite revogado")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "invitation.not_found")
  @ProblemResponse(
      status = 409,
      codes = {"invitation.not_pending", "organization.membership_changed_concurrently"})
  @DeleteMapping(path = INVITATION_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void revoke(TenantAccess access, @PathVariable("invitationId") String invitationId);
}
