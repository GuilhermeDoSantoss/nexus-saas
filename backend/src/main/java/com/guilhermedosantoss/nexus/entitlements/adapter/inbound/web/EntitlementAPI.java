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
 * Plan and usage of an organization, browser API (ENT-05, FR-ENT-05, Blueprint BP-API-06): the two
 * reads the blueprint names, both answered by {@code GetEntitlementSummaryUseCase} (UC-ENT-01), so
 * they always agree. Session required; the organization comes from the route through the tenant
 * resolver. Every role reads both (decision D3); neither carries financial data.
 *
 * <ul>
 *   <li>{@code GET …/{tenantId}/usage}: quota and usage. The plan whose limit applies, the active
 *       project limit, the active projects, the slots left and whether the organization is over its
 *       plan (a PRO period that ended with more active projects than FREE allows; ADR-012).
 *   <li>{@code GET …/{tenantId}/subscription}: the plan in force and, for a PRO period, when it
 *       started and when it ends. {@code period} is {@code null} on the FREE baseline.
 * </ul>
 *
 * <p>Common answers: {@code 401} without a session; {@code 404 tenant.not_found} without an active
 * membership; {@code 403 tenant.suspended}. Never cached ({@code no-store}): usage changes with
 * every creation and archive. Not exposed on the integration API.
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
