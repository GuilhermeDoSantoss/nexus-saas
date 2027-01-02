package com.guilhermedosantoss.nexus.payments.application.dto;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Como se pode comprar agora ({@code PAY-08}, {@code WEB-09}).
 *
 * @param environment o que acontece com o dinheiro; vazio onde não há provedor
 * @param methods os meios, na ordem em que o produto os apresenta; vazia onde não há compra
 */
public record PaymentOptions(
    Optional<PaymentEnvironment> environment, List<PaymentOption> methods) {

  /** Um ambiente em que nada se compra. */
  public static final PaymentOptions NONE = new PaymentOptions(Optional.empty(), List.of());

  public PaymentOptions {
    Objects.requireNonNull(environment, "environment");
    methods = List.copyOf(methods);
    if (environment.isEmpty() && !methods.isEmpty()) {
      throw new IllegalArgumentException("A method belongs to a provider");
    }
  }
}
