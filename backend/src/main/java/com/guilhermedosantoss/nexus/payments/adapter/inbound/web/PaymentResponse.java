package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import java.time.Instant;

/**
 * Um pagamento como o OWNER da organização o vê. Não há referência do provedor, porque ninguém fora
 * da plataforma precisa dela, nem nada de quem paga ou de um cartão, porque nada disso é guardado.
 *
 * @param id o identificador gerado pelo servidor
 * @param plan o plano que está sendo comprado
 * @param method como é pago
 * @param status onde o pagamento está; {@code CREATED} e {@code PROCESSING} esperam o provedor,
 *     {@code AWAITING_PAYMENT} espera quem vai pagar
 * @param amountCents quanto, em centavos inteiros
 * @param currency a moeda do valor, ISO 4217
 * @param periodDays quantos dias ele compra, contados da confirmação
 * @param pixCode o texto para colar no aplicativo do banco, que é também o que o QR code diz;
 *     {@code null} para um cartão, e depois de o pagamento ter um desfecho; não paga mais depois de
 *     {@code expiresAt}
 * @param expiresAt até quando o Pix pode ser pago, ISO 8601 em UTC; {@code null} para um cartão
 * @param confirmedAt quando o dinheiro foi confirmado, ISO 8601 em UTC; {@code null} até lá
 * @param createdAt a hora da criação, pelo relógio do banco, ISO 8601 em UTC
 */
public record PaymentResponse(
    String id,
    String plan,
    String method,
    String status,
    long amountCents,
    String currency,
    int periodDays,
    String pixCode,
    String expiresAt,
    String confirmedAt,
    String createdAt) {

  static PaymentResponse of(PaymentDetails payment) {
    return new PaymentResponse(
        payment.id().toString(),
        payment.plan().name(),
        payment.method().name(),
        payment.status().name(),
        payment.price().cents(),
        payment.price().currency().getCurrencyCode(),
        payment.periodDays(),
        payment.pixCode().map(PixCode::value).orElse(null),
        payment.expiresAt().map(Instant::toString).orElse(null),
        payment.confirmedAt().map(Instant::toString).orElse(null),
        payment.createdAt().toString());
  }

  /** Quem tem o código pode pagar com ele, então ele não chega a uma linha de log. */
  @Override
  public String toString() {
    return "PaymentResponse[id=%s, method=%s, status=%s]".formatted(id, method, status);
  }
}
