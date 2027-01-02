package com.guilhermedosantoss.nexus.entitlements.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * O período que um pagamento confirmado comprou ({@code PAY-04}).
 *
 * @param context a organização que pagou. A identidade nele não ativou nada: quem ativa é a
 *     plataforma, e a trilha de auditoria diz isso
 * @param paymentId o pagamento, que compra um período e nunca outro
 * @param confirmedAt o instante da confirmação, quando o período começa ({@code GOV-39}): a
 *     organização não perde o tempo que o dinheiro levou para ser percebido
 * @param periodDays quantos dias foram comprados, como registrado com o pagamento. Não são lidos de
 *     novo do catálogo: ele pode ter mudado desde que a organização pagou
 */
public record ActivateSubscriptionCommand(
    TenantContext context, UUID paymentId, Instant confirmedAt, int periodDays) {

  public ActivateSubscriptionCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    if (periodDays <= 0) {
      throw new IllegalArgumentException("A payment buys at least one day");
    }
  }
}
