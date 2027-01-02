package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Plano e consumo de uma organização, na API do navegador (ENT-05, FR-ENT-05, BP-API-06): as duas
 * leituras que o blueprint nomeia, ambas respondidas por {@code GetEntitlementSummaryUseCase}
 * (UC-ENT-01), então elas sempre concordam. Exige sessão; a organização vem da rota, pelo
 * resolvedor de acesso. Todo papel lê as duas (decisão D3); nenhuma leva dados financeiros.
 *
 * <ul>
 *   <li>{@code GET …/{tenantId}/usage}: quota e consumo. O plano cujo limite vale, o limite de
 *       projetos ativos, os projetos ativos, as vagas que restam e se a organização está acima do
 *       plano (um período PRO que terminou com mais projetos ativos do que o FREE permite;
 *       ADR-012).
 *   <li>{@code GET …/{tenantId}/subscription}: o plano em vigor e, num período PRO, quando ele
 *       começou e quando termina. {@code period} é {@code null} no FREE.
 * </ul>
 *
 * <p>Respostas comuns: {@code 401} sem sessão; {@code 404 tenant.not_found} sem uma membership
 * ativa; {@code 403 tenant.suspended}. Nunca fica em cache ({@code no-store}): o consumo muda a
 * cada criação e arquivamento. Não é exposta na API de integração.
 */
public interface EntitlementAPI {

  String USAGE_PATH = "/app/api/v1/organizations/{tenantId}/usage";

  String SUBSCRIPTION_PATH = "/app/api/v1/organizations/{tenantId}/subscription";

  @Tag(name = "Plano e consumo")
  @Operation(
      operationId = "getUsage",
      summary = "Consumo e limites",
      description =
          "Plano cujo limite vale agora, limite e número de projetos ativos, vagas livres e se a"
              + " organização está acima do plano (um PRO que venceu com mais projetos ativos do que"
              + " o FREE permite). Todos os papéis leem; sem dado financeiro.")
  @ApiResponse(
      responseCode = "200",
      description = "Consumo atual",
      content =
          @Content(
              schema = @Schema(implementation = UsageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"plan": "FREE", "activeProjectLimit": 5, "activeProjects": 3, "slotsLeft": 2,
                           "overLimit": false, "asOf": "2026-12-26T14:05:31.204Z"}
                          """)))
  @GetMapping(path = USAGE_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<UsageResponse> usage(TenantAccess access);

  @Tag(name = "Plano e consumo")
  @Operation(
      operationId = "getSubscription",
      summary = "Plano vigente",
      description =
          "O plano em vigor e, para um período PRO, o início e o fim. `period` é `null` no FREE.")
  @ApiResponse(
      responseCode = "200",
      description = "Plano vigente",
      content =
          @Content(
              schema = @Schema(implementation = SubscriptionResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"plan": "PRO", "period": {"startsAt": "2026-12-20T10:00:00Z", "endsAt": "2027-01-19T10:00:00Z"},
                           "asOf": "2026-12-26T14:05:31.204Z"}
                          """)))
  @GetMapping(path = SUBSCRIPTION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<SubscriptionResponse> subscription(TenantAccess access);
}
