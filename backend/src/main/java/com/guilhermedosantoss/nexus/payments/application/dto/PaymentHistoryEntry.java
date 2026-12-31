package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Um pagamento no histórico da organização ({@code PAY-10}, FR-PAY-11): o que foi comprado, como,
 * por quanto, quando e como terminou, com o que aconteceu ao dinheiro depois.
 *
 * <p><b>Por que o status não basta.</b> O desfecho de um pagamento é definitivo, e o dinheiro nem
 * sempre o respeita. Um Pix pago depois da validade continua {@code EXPIRED}; um pagamento que foi
 * devolvido, ou que foi confirmado com outro período em vigor e não começou nenhum, continua {@code
 * CONFIRMED}. {@code divergences} e {@code reversals} dizem isso. Os dois são vazios em quase todo
 * pagamento.
 *
 * <p><b>O que fica de fora.</b> O código de um Pix, com que se paga: quem quer continuar um
 * pagamento em aberto lê aquele pagamento ({@link PaymentDetails}). A referência no provedor, quem
 * pediu o pagamento, a chave de idempotência, e o operador e o chamado de um tratamento, de que só
 * a plataforma precisa. Nada de quem paga ou de um cartão chega a ser guardado ({@code GOV-19}).
 *
 * @param id o nosso identificador, aquele pelo qual o pagamento é lido
 * @param plan o que foi comprado
 * @param method como é pago
 * @param status onde o pagamento está
 * @param price quanto, como o catálogo dizia quando ele foi criado
 * @param periodDays quantos dias estavam à venda; se eles começaram não é este número que diz
 * @param expiresAt até quando um Pix pode ou podia ser pago; vazio para um cartão
 * @param confirmedAt quando o dinheiro foi confirmado; vazio quando não foi
 * @param createdAt quando ele foi criado
 * @param divergences dinheiro que chegou para este pagamento e não comprou nada, o mais antigo
 *     primeiro
 * @param reversals dinheiro do período que este pagamento comprou e que voltou, o mais antigo
 *     primeiro
 */
public record PaymentHistoryEntry(
    PaymentId id,
    PaidPlan plan,
    PaymentMethod method,
    PaymentStatus status,
    Money price,
    int periodDays,
    Optional<Instant> expiresAt,
    Optional<Instant> confirmedAt,
    Instant createdAt,
    List<DivergentMoney> divergences,
    List<Reversal> reversals) {

  public PaymentHistoryEntry {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(price, "price");
    Objects.requireNonNull(expiresAt, "expiresAt");
    Objects.requireNonNull(confirmedAt, "confirmedAt");
    Objects.requireNonNull(createdAt, "createdAt");
    divergences = List.copyOf(Objects.requireNonNull(divergences, "divergences"));
    reversals = List.copyOf(Objects.requireNonNull(reversals, "reversals"));
  }

  /**
   * Este pagamento com o que aconteceu ao dinheiro dele, que é lido depois de a página ser
   * conhecida.
   */
  public PaymentHistoryEntry with(List<DivergentMoney> divergences, List<Reversal> reversals) {
    return new PaymentHistoryEntry(
        id,
        plan,
        method,
        status,
        price,
        periodDays,
        expiresAt,
        confirmedAt,
        createdAt,
        divergences,
        reversals);
  }

  /** Onde começa a página depois deste pagamento. */
  public PaymentCursor position() {
    return new PaymentCursor(createdAt, id);
  }
}
