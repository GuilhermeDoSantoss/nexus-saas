package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.DivergentMoney;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.payments.application.dto.Reversal;
import java.time.Instant;
import java.util.List;

/**
 * Um pagamento no histórico que um OWNER da organização lê ({@code PAY-10}). O código de um Pix não
 * está aqui: a página que continua um pagamento em aberto o lê no endereço dele. Também não está
 * nada que identifique a cobrança no provedor, nem quem a tratou.
 *
 * @param id o identificador gerado pelo servidor, com que se lê o pagamento no endereço dele
 * @param plan o plano que foi comprado
 * @param method como é pago
 * @param status onde o pagamento está; o desfecho é definitivo, mesmo quando o dinheiro voltou
 * @param amountCents quanto foi cobrado, em centavos inteiros
 * @param currency a moeda do valor, ISO 4217
 * @param periodDays quantos dias estavam à venda. Eles começam com a confirmação, menos para um
 *     pagamento confirmado com outro período em vigor, que tem um {@code DUPLICATE_PAYMENT} entre
 *     as divergências e não começa nenhum
 * @param createdAt a hora da criação, pelo relógio do banco, ISO 8601 em UTC
 * @param expiresAt até quando o Pix pode ou podia ser pago, ISO 8601 em UTC; {@code null} para um
 *     cartão
 * @param confirmedAt quando o dinheiro foi confirmado, ISO 8601 em UTC; {@code null} quando não foi
 * @param divergences dinheiro que chegou para este pagamento e não comprou nada, o mais antigo
 *     primeiro, com a devolução dele quando houve uma; quase sempre vazio
 * @param reversals dinheiro de um pagamento que comprou um período e que voltou a quem pagou, o
 *     mais antigo primeiro; quase sempre vazio
 */
public record PaymentHistoryEntryResponse(
    String id,
    String plan,
    String method,
    String status,
    long amountCents,
    String currency,
    int periodDays,
    String createdAt,
    String expiresAt,
    String confirmedAt,
    List<PaymentDivergence> divergences,
    List<PaymentReversal> reversals) {

  /**
   * Dinheiro que não comprou nada ({@code GOV-39}).
   *
   * @param reason por quê
   * @param amountCents quanto chegou, em centavos inteiros de {@code currency}
   * @param currency a moeda que o provedor disse, ISO 4217
   * @param detectedAt quando a plataforma o achou, ISO 8601 em UTC
   * @param outcome como foi resolvido; {@code null} enquanto espera alguém
   * @param treatedAt quando foi resolvido, ISO 8601 em UTC; {@code null} enquanto espera
   */
  public record PaymentDivergence(
      String reason,
      long amountCents,
      String currency,
      String detectedAt,
      String outcome,
      String treatedAt) {

    static PaymentDivergence of(DivergentMoney money) {
      return new PaymentDivergence(
          money.reason().name(),
          money.received().cents(),
          money.received().currency().getCurrencyCode(),
          money.detectedAt().toString(),
          money.treatment().map(treatment -> treatment.outcome().name()).orElse(null),
          money.treatment().map(treatment -> treatment.treatedAt().toString()).orElse(null));
    }
  }

  /**
   * Dinheiro que tinha comprado um período e voltou.
   *
   * @param kind {@code REFUND} quando foi devolvido no provedor, {@code CHARGEBACK} quando quem
   *     pagou o contestou no próprio banco
   * @param recordedAt quando foi registrado aqui, ISO 8601 em UTC
   */
  public record PaymentReversal(String kind, String recordedAt) {

    static PaymentReversal of(Reversal reversal) {
      return new PaymentReversal(reversal.kind().name(), reversal.recordedAt().toString());
    }
  }

  static PaymentHistoryEntryResponse of(PaymentHistoryEntry payment) {
    return new PaymentHistoryEntryResponse(
        payment.id().toString(),
        payment.plan().name(),
        payment.method().name(),
        payment.status().name(),
        payment.price().cents(),
        payment.price().currency().getCurrencyCode(),
        payment.periodDays(),
        payment.createdAt().toString(),
        payment.expiresAt().map(Instant::toString).orElse(null),
        payment.confirmedAt().map(Instant::toString).orElse(null),
        payment.divergences().stream().map(PaymentDivergence::of).toList(),
        payment.reversals().stream().map(PaymentReversal::of).toList());
  }
}
