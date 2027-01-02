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
 * Membros de uma organização na superfície do navegador ({@code ACC-02}).
 *
 * <p>Toda rota nomeia a organização em {@code {tenantId}} e recebe um {@link TenantAccess}
 * resolvido para a pessoa da sessão ({@code ISO-06}): a falta de membership, ou uma revogada, é
 * {@code 404 tenant.not_found} antes de qualquer coisa daqui rodar; uma organização suspensa é
 * {@code 403 tenant.suspended}. Sem sessão, a resposta é {@code 401}; uma escrita sem o token de
 * CSRF é {@code 403 auth.csrf_rejected}.
 *
 * <ul>
 *   <li>{@code GET .../members} lista com papel e situação (OWNER, ADMIN, MANAGER). {@code
 *       status=ACTIVE} (o padrão) ou {@code REVOKED}, para o histórico de remoções.
 *   <li>{@code GET .../collaborators} lista os membros ativos só com identificador e nome de
 *       exibição (todo papel menos VIEWER).
 *   <li>{@code PATCH .../members/{identityId}} com {@code {"role": "..."}} muda o papel; {@code
 *       200} com o membro, também quando o papel já era o pedido.
 *   <li>{@code DELETE .../members/{identityId}} remove o membro: {@code 204}; a membership é
 *       revogada e mantida como histórico.
 * </ul>
 *
 * <p>As listas são paginadas: {@code limit} de 1 a 100 (50 por padrão) e o {@code cursor} opaco do
 * {@code nextCursor} da página anterior, que é {@code null} na última. Erros: {@code 400} para
 * {@code limit}, {@code status}, {@code cursor}, identificador de membro ou papel inválido; {@code
 * 403 authorization.permission_denied} quando o papel não permite a ação sobre aquele membro;
 * {@code 404 organization.member_not_found}; {@code 409 organization.last_owner}, {@code
 * organization.membership_already_revoked} ou {@code organization.membership_changed_concurrently};
 * {@code 503} quando o banco está indisponível ou uma mudança simultânea segurou as linhas por
 * tempo demais, sem nada alterado.
 *
 * <p>Não é exposta na API de integração ({@code /api/v1}): a administração de membros é para
 * pessoas; um service principal não tem papel (ADR-016).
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
