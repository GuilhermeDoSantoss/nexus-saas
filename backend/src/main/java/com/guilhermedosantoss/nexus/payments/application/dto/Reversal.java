package com.guilhermedosantoss.nexus.payments.application.dto;

import java.time.Instant;
import java.util.Objects;

/**
 * O dinheiro de um pagamento que comprou um período, e que voltou a quem pagou. O pagamento
 * continua {@code CONFIRMED}, porque foi, e o período dele é suspenso se ainda está correndo
 * (ADR-012). Um pagamento pode ter um de cada tipo.
 *
 * <p>Um pagamento confirmado com outro período em vigor não comprou nada, e a devolução do dinheiro
 * dele não está aqui: é o que se fez sobre a divergência dele ({@link DivergentMoney}).
 *
 * @param kind de que jeito ele voltou
 * @param recordedAt quando um operador o registrou, o que pode ser depois de ter acontecido
 */
public record Reversal(Kind kind, Instant recordedAt) {

  public Reversal {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(recordedAt, "recordedAt");
  }

  /**
   * De que jeito. Os outros atos que um operador registra sobre um pagamento não são deste tipo: o
   * que se fez sobre uma divergência é contado com ela, e achar a cobrança de um pagamento, ou que
   * não há nenhuma, não movimenta dinheiro.
   */
  public enum Kind {
    /** Foi devolvido a quem pagou, no provedor. */
    REFUND,
    /** Quem pagou o contestou no próprio banco. */
    CHARGEBACK
  }
}
