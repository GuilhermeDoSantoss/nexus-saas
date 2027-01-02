package com.guilhermedosantoss.nexus.payments.domain.payment;

import java.util.Objects;
import java.util.Optional;

/**
 * O que o provedor precisa saber de quem paga para criar uma cobrança, e que só existe durante a
 * requisição da compra ({@code GOV-19}).
 *
 * <p>Fica junto para haver um lugar só a proteger, e fora de {@link Payment} e da impressão da
 * compra ({@link PurchaseFingerprint}), que são gravados. O cartão ainda tem outro motivo para não
 * entrar na impressão: o mesmo cartão cifrado duas vezes dá textos diferentes, e a repetição de uma
 * compra pareceria outra.
 *
 * @param document o CPF ou o CNPJ de quem paga
 * @param card o cartão, já cifrado, quando a compra é por um que o provedor em uso cobra
 */
public record Payer(PayerDocument document, Optional<EncryptedCard> card) {

  public Payer {
    Objects.requireNonNull(document, "document");
    Objects.requireNonNull(card, "card");
  }

  /** Quem paga por um meio que não pede cartão. */
  public static Payer identifiedBy(PayerDocument document) {
    return new Payer(document, Optional.empty());
  }
}
