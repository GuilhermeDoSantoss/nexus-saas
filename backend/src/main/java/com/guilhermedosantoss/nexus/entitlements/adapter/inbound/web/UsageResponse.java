package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;

/**
 * Quota e consumo como a API do navegador os mostra ({@code GET …/usage}, ENT-05). {@code plan}
 * nomeia o plano cujo limite vale; {@code asOf} é o instante do banco em que se leu, em ISO-8601
 * UTC.
 */
public record UsageResponse(
    String plan,
    int activeProjectLimit,
    int activeProjects,
    int slotsLeft,
    boolean overLimit,
    String asOf) {

  static UsageResponse of(EntitlementSummary summary) {
    return new UsageResponse(
        summary.plan().name(),
        summary.activeProjectLimit(),
        summary.activeProjects(),
        summary.slotsLeft(),
        summary.overLimit(),
        summary.asOf().toString());
  }
}
