package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Um pagamento como a organização dele pode vê-lo. Fica de fora o que só a plataforma precisa: a
 * referência no provedor, qual provedor é e a versão. Não há nada de quem paga para deixar de fora,
 * porque nada dessa pessoa é guardado ({@code GOV-19}).
 *
 * @param id o nosso identificador, aquele pelo qual o pagamento é lido
 * @param plan o que está sendo comprado
 * @param method como é pago
 * @param status onde o pagamento está
 * @param price quanto, como o catálogo dizia quando ele foi criado
 * @param periodDays quantos dias ele compra, contados da confirmação
 * @param pixCode o código para pagar, enquanto um Pix não tem desfecho; não paga mais depois de
 *     {@code expiresAt}
 * @param expiresAt até quando um Pix pode ser pago; vazio para um cartão
 * @param confirmedAt quando o dinheiro foi confirmado; vazio até lá
 * @param createdAt quando ele foi criado
 */
public record PaymentDetails(
    PaymentId id,
    PaidPlan plan,
    PaymentMethod method,
    PaymentStatus status,
    Money price,
    int periodDays,
    Optional<PixCode> pixCode,
    Optional<Instant> expiresAt,
    Optional<Instant> confirmedAt,
    Instant createdAt) {

  public PaymentDetails {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(pixCode, "pixCode");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    Objects.requireNonNull(createdAt, "createdAt");
  }

  /**
   * Se o provedor ainda precisa dizer algo antes de alguém poder agir: a cobrança não foi
   * respondida, ou o resultado dela é desconhecido. Um Pix que espera quem vai pagar não é este
   * caso, porque o próximo passo é dessa pessoa.
   */
  public boolean resultPending() {
    return status == PaymentStatus.CREATED || status == PaymentStatus.PROCESSING;
  }
}
