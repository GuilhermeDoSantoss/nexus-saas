package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.shared.domain.money.Money;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Dinheiro que o provedor recebeu e que não comprou nada ({@code GOV-39}), como a organização fica
 * sabendo dele. Ele não quitou o pagamento, ou quitou com um período já em vigor ({@link
 * DivergenceReason#DUPLICATE_PAYMENT}): aquele pagamento está confirmado e não começou período
 * nenhum.
 *
 * @param reason por que não comprou nada
 * @param received quanto chegou, na moeda que o provedor disse
 * @param detectedAt quando a plataforma o achou, o que pode ser depois de ter sido pago
 * @param treatment o que uma pessoa fez sobre ele; vazio enquanto espera alguém
 */
public record DivergentMoney(
    DivergenceReason reason, Money received, Instant detectedAt, Optional<Treatment> treatment) {

  public DivergentMoney {
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(received, "received");
    Objects.requireNonNull(detectedAt, "detectedAt");
    Objects.requireNonNull(treatment, "treatment");
  }

  /**
   * O que um operador da plataforma declarou depois de resolver. A plataforma não movimenta
   * dinheiro.
   */
  public enum Outcome {
    /** O dinheiro foi devolvido a quem pagou, no provedor. */
    MONEY_RETURNED,
    /** Não havia o que devolver: por exemplo, o provedor já tinha devolvido. */
    NOTHING_TO_RETURN
  }

  /**
   * O fim de uma divergência. Por quem e com qual chamado é da operação da plataforma, e não é
   * contado aqui.
   */
  public record Treatment(Outcome outcome, Instant treatedAt) {

    public Treatment {
      Objects.requireNonNull(outcome, "outcome");
      Objects.requireNonNull(treatedAt, "treatedAt");
    }
  }
}
