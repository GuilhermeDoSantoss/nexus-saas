package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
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

  @GetMapping(path = USAGE_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<UsageResponse> usage(TenantAccess access);

  @GetMapping(path = SUBSCRIPTION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<SubscriptionResponse> subscription(TenantAccess access);
}
