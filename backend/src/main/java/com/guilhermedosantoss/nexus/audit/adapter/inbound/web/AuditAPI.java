package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * A trilha de auditoria da organização, na API do navegador (AUD-03, FR-AUD-03, BP-API-06).
 *
 * <p>{@code GET /app/api/v1/organizations/{tenantId}/audit?action=&resourceType=&resourceId=&from=
 * &to=&limit=50&cursor=}: do mais recente ao mais antigo, com empate pelo identificador, só para
 * OWNER e ADMIN ({@code AUDIT_READ}); um ADMIN também vê eventos sobre OWNERs (decisão D7). Os
 * filtros são exatos e se combinam com E (decisão D6): {@code action} e {@code resourceType} nas
 * formas fechadas da trilha, {@code resourceId} como foi registrado, {@code from} inclusivo e
 * {@code to} exclusivo, como instantes ISO-8601. Respostas: {@code 200 {items, nextCursor}}; {@code
 * 400 audit.invalid_filter} ou {@code audit.invalid_cursor}; {@code 403} para MANAGER, MEMBER e
 * VIEWER; {@code 401} sem sessão; {@code 404 tenant.not_found}; {@code 403 tenant.suspended}. Nunca
 * fica em cache.
 *
 * <p>O que acontece com um pagamento é registrado na trilha e nunca listado aqui, para papel
 * nenhum: esta rota também é de um ADMIN, que não pode ler nada financeiro ({@code GOV-25}).
 *
 * <p>É só de leitura: a trilha só recebe acréscimos, e nada aqui a altera. Não é exposta na API de
 * integração.
 */
public interface AuditAPI {

  String AUDIT_PATH = "/app/api/v1/organizations/{tenantId}/audit";

  @Tag(name = "Auditoria")
  @Operation(
      operationId = "listAuditEvents",
      summary = "Trilha de auditoria",
      description =
          "Eventos da organização, mais recentes primeiro, só para OWNER e ADMIN. Filtros exatos e"
              + " combinados: ação, tipo e identificador de recurso, período `[from, to)`. O autor"
              + " vem com identificador e nome atual (`null` se saiu da organização); nunca e-mail."
              + " Os eventos de pagamento não aparecem aqui, para nenhum papel.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página da trilha",
      content =
          @Content(
              schema = @Schema(implementation = AuditPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "1f2e3d4c-5b6a-4978-8a9b-0c1d2e3f4a5b", "occurredAt": "2026-12-26T13:58:02.117Z",
                            "action": "membership.role_changed", "resourceType": "membership",
                            "resourceId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a",
                            "actor": {"identityId": "8e1d2c3b-4a59-4687-9a0b-1c2d3e4f5a6b", "currentDisplayName": "Ana Souza"},
                            "previousRole": "MEMBER", "newRole": "MANAGER"}],
                           "nextCursor": null}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {"audit.invalid_filter", "audit.invalid_cursor"})
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = AUDIT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<AuditPageResponse> list(
      TenantAccess access,
      @Parameter(description = "Ação exata do catálogo, ex. `project.created`.")
          @RequestParam(name = "action", required = false)
          String action,
      @Parameter(description = "Tipo de recurso exato, ex. `project`.")
          @RequestParam(name = "resourceType", required = false)
          String resourceType,
      @Parameter(description = "Identificador do recurso, como gravado.")
          @RequestParam(name = "resourceId", required = false)
          String resourceId,
      @Parameter(description = "Instante ISO-8601 inicial, incluído.")
          @RequestParam(name = "from", required = false)
          String from,
      @Parameter(description = "Instante ISO-8601 final, excluído.")
          @RequestParam(name = "to", required = false)
          String to,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);
}
