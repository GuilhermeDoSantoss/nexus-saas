package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Objects;
import java.util.Optional;

/**
 * O pagamento sobre o qual o provedor deve ser consultado ({@code PAY-04}). Não carrega nada do que
 * uma notificação ou um navegador disse sobre o dinheiro: o que eles dizem não é evidência.
 *
 * <p>As duas cobranças abaixo só dizem por qual perguntar, e nunca o que aconteceu: é a resposta do
 * provedor que liga uma cobrança ao pagamento.
 *
 * @param context a organização do pagamento, encontrada pelo próprio pagamento e nunca tirada da
 *     mensagem que iniciou isto. A identidade nele não é a autora do que acontece: a trilha de
 *     auditoria nomeia a plataforma
 * @param paymentId o pagamento
 * @param located a cobrança que uma pessoa diz ser a deste pagamento, para um pagamento que não
 *     conhece a dele; ignorada por um que conhece
 * @param notified uma cobrança que o próprio provedor anunciou ({@code PAY-05}). Pergunta-se por
 *     ela saiba o pagamento o que souber: uma segunda cobrança do mesmo pagamento também é dinheiro
 *     de alguém, e uma que está confirmada aqui pode ter mudado lá
 * @param mayHaveAnotherCharge se o provedor anunciou uma cobrança que pode ser a deste pagamento, e
 *     não respondeu por ela, ou se quem pergunta não sabe se ele anunciou alguma. O prazo para
 *     pagar um Pix não decide nada então: o dinheiro dele pode estar lá
 */
public record ConfirmPaymentCommand(
    TenantContext context,
    PaymentId paymentId,
    Optional<ProviderReference> located,
    Optional<ProviderReference> notified,
    boolean mayHaveAnotherCharge) {

  public ConfirmPaymentCommand {
    Objects.requireNonNull(context, "context");
    Objects.requireNonNull(paymentId, "paymentId");
    Objects.requireNonNull(located, "located");
    Objects.requireNonNull(notified, "notified");
  }

  /** O pagamento conhece a própria cobrança, ou ninguém conhece. */
  public ConfirmPaymentCommand(TenantContext context, PaymentId paymentId) {
    this(context, paymentId, Optional.empty(), Optional.empty(), false);
  }

  /** A cobrança do pagamento, que pode só ser conhecida pelo que uma pessoa disse. */
  public static ConfirmPaymentCommand aboutItsCharge(
      TenantContext context,
      PaymentId paymentId,
      Optional<ProviderReference> located,
      boolean mayHaveAnotherCharge) {
    return new ConfirmPaymentCommand(
        context, paymentId, located, Optional.empty(), mayHaveAnotherCharge);
  }

  /** A cobrança que o provedor anunciou. */
  public static ConfirmPaymentCommand aboutTheAnnounced(
      TenantContext context, PaymentId paymentId, ProviderReference charge) {
    return new ConfirmPaymentCommand(
        context, paymentId, Optional.empty(), Optional.of(charge), false);
  }
}
