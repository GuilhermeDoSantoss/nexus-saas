package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;

/**
 * Quota and usage as the browser API shows them ({@code GET …/usage}, ENT-05). {@code plan} names
 * the plan whose limit applies; {@code asOf} is the database instant of the reading, ISO-8601 UTC.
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
