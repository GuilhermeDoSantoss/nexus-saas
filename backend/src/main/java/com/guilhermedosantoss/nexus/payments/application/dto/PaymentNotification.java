package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import java.util.Objects;
import java.util.Optional;

/**
 * O que a plataforma aproveita de uma notificação do provedor de pagamento ({@code PAY-05}): sobre
 * qual cobrança perguntar, e mais nada.
 *
 * <p>O que falta é de propósito. O status e o valor que a mensagem traz não são evidência (ADR-007,
 * seção 6), os dados de quem paga não têm uso aqui ({@code GOV-19}), e não há organização nela,
 * porque a mensagem poderia citar qualquer uma ({@code FR-PAY-14}).
 *
 * @param charge a cobrança, como o provedor a chama
 * @param payment o nosso identificador, como o provedor o devolveu; vazio quando a mensagem não
 *     traz nenhum, ou traz algo que esta plataforma não poderia ter enviado
 */
public record PaymentNotification(ProviderReference charge, Optional<PaymentId> payment) {

  public PaymentNotification {
    Objects.requireNonNull(charge, "charge");
    Objects.requireNonNull(payment, "payment");
  }
}
