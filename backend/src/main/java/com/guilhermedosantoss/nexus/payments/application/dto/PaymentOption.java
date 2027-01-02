package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import java.util.Objects;
import java.util.Optional;

/**
 * Um meio pelo qual se pode comprar agora ({@code PAY-08}).
 *
 * @param method o meio
 * @param cardKey a chave com que a página cifra o cartão; vazia quando a compra não pede um
 */
public record PaymentOption(PaymentMethod method, Optional<CardPublicKey> cardKey) {

  public PaymentOption {
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(cardKey, "cardKey");
  }
}
