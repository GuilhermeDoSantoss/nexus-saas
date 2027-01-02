package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.dto.EntitlementSummary;
import java.time.Instant;

/**
 * O plano em vigor e a validade dele, como a API do navegador os mostra ({@code GET
 * …/subscription}, ENT-05). {@code period} é {@code null} no FREE, que nunca termina; num período
 * PRO, diz quando ele começou e quando termina, em ISO-8601 UTC. Sem preço, pagamento ou referência
 * do provedor (decisão D3).
 */
public record SubscriptionResponse(String plan, Period period, String asOf) {

  /** O período pago em vigor. */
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
