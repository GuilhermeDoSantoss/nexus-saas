package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import java.time.Instant;

/**
 * The plan in force and its validity as the browser API shows them ({@code GET …/subscription},
 * ENT-05). {@code period} is {@code null} on the FREE baseline, which never ends; for a PRO period
 * it holds when the period started and when it ends, ISO-8601 UTC. No price, payment or provider
 * reference (decision D3).
 */
public record SubscriptionResponse(String plan, Period period, String asOf) {

  /** The paid period in force. */
  public record Period(String startsAt, String endsAt) {}

  static SubscriptionResponse of(EntitlementSummary summary) {
    Period period =
        summary
            .periodStartsAt()
            .map(startsAt ->
                new Period(
                    startsAt.toString(),
                    summary.periodEndsAt().map(Instant::toString).orElse(null)))
            .orElse(null);
    return new SubscriptionResponse(summary.plan().name(), period, summary.asOf().toString());
  }
}
