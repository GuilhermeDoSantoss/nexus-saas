package com.guilhermedosantoss.nexus.organizations.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

  @Tag(name = "Membros")
  @Operation(
      operationId = "listMembers",
      summary = "Listar membros",
      description =
          "Membros com papel e status, para OWNER, ADMIN e MANAGER. `status=REVOKED` mostra o"
              + " histórico de remoções.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de membros",
      content =
          @Content(
              schema = @Schema(implementation = MemberPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "displayName": "Bruno Lima", "role": "MEMBER", "status": "ACTIVE", "joinedAt": "2026-12-21T09:12:44Z", "revokedAt": null}], "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "organization.invalid_member_cursor")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = MEMBERS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  MemberPageResponse listMembers(
      TenantAccess access,
      @Parameter(description = "`ACTIVE` (padrão) ou `REVOKED`.")
          @RequestParam(name = "status", defaultValue = "ACTIVE")
          MemberStatusParameter status,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Membros")
  @Operation(
      operationId = "listCollaborators",
      summary = "Visão de colaboração",
      description =
          "Membros ativos só com identificador e nome de exibição, sem papel; todos os papéis"
              + " exceto VIEWER.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página de colaboradores",
      content =
          @Content(
              schema = @Schema(implementation = CollaboratorPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "displayName": "Bruno Lima"}], "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "organization.invalid_member_cursor")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = COLLABORATORS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  CollaboratorPageResponse listCollaborators(
      TenantAccess access,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

  @Tag(name = "Membros")
  @Operation(
      operationId = "changeMemberRole",
      summary = "Trocar o papel de um membro",
      description =
          "OWNER troca qualquer papel; ADMIN atua sobre membros que não são OWNER e não concede"
              + " OWNER. O último OWNER nunca perde o papel, nem sob concorrência. `200` também"
              + " quando o papel já era o pedido.")
  @ApiResponse(
      responseCode = "200",
      description = "Papel do membro",
      content =
          @Content(
              schema = @Schema(implementation = ChangedMemberResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a", "role": "MANAGER"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"identity.invalid_identifier", "organization.invalid_member_role"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "organization.member_not_found")
  @ProblemResponse(
      status = 409,
      codes = {
        "organization.last_owner",
        "organization.membership_already_revoked",
        "organization.membership_changed_concurrently"
      })
  @PatchMapping(
      path = MEMBER_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ChangedMemberResponse changeRole(
      TenantAccess access,
      @PathVariable("identityId") String identityId,
      @Valid @RequestBody ChangeMemberRoleRequest request);

  @Tag(name = "Membros")
  @Operation(
      operationId = "removeMember",
      summary = "Remover membro",
      description =
          "Revoga a membership e a guarda como histórico. Na mesma transação, o membro sai dos"
              + " projetos, deixa as tarefas e os convites que emitiu são revogados.")
  @ApiResponse(responseCode = "204", description = "Membro removido")
  @ProblemResponse(status = 400, codes = "identity.invalid_identifier")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "organization.member_not_found")
  @ProblemResponse(
      status = 409,
      codes = {
        "organization.last_owner",
        "organization.membership_already_revoked",
        "organization.membership_changed_concurrently"
      })
  @DeleteMapping(path = MEMBER_PATH)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void remove(TenantAccess access, @PathVariable("identityId") String identityId);
}
