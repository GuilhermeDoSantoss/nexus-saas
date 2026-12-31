package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.dto.NotificationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentNotification;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Implementação padrão de {@link ReceivePaymentNotificationUseCase}: acha o pagamento, anota a
 * cobrança e adianta a próxima consulta dele, as duas últimas numa transação curta só.
 *
 * <p><b>Por que o provedor não é perguntado aqui mesmo.</b> A resposta dele pode levar segundos,
 * quanto tempo quem envia uma notificação espera não é publicado, e uma rajada de mensagens viraria
 * uma rajada de perguntas. A notificação também precisaria de uma resposta própria para cada falha
 * que a reconciliação já trata: um provedor fora de alcance, dois workers com o mesmo pagamento,
 * uma aplicação que para no meio. Por isso ela só diz que há o que perguntar, e um lugar só
 * pergunta.
 *
 * <p><b>Como o pagamento é achado.</b> Pela cobrança, que é como a plataforma anotou a ligação.
 * Quando nenhum pagamento tem aquela cobrança, pelo nosso próprio identificador: a resposta que
 * trouxe a cobrança se perdeu, ou ainda não chegou, e esta mensagem é o único caminho automático
 * até ela (ADR-007, seção 3). Qual dos dois foi não muda nada depois: uma cobrança que o pagamento
 * não conhece só é ligada a ele se o provedor, perguntado, a mostrar como daquele pagamento.
 */
public final class DefaultReceivePaymentNotificationUseCase
    implements ReceivePaymentNotificationUseCase {

  /**
   * A menor pausa entre duas perguntas sobre um pagamento. O provedor anuncia cada mudança de uma
   * cobrança, então duas mensagens com um segundo de diferença são comuns, e uma pergunta responde
   * às duas.
   */
  static final Duration PAUSE = Duration.ofSeconds(15);

  /**
   * Quantas cobranças de um pagamento podem esperar resposta. Um pagamento tem uma cobrança, ou
   * duas quando a criação foi repetida e o provedor fez as duas. Cada uma que espera é uma pergunta
   * em toda consulta do pagamento, e segura os pagamentos atrás dele.
   */
  static final int MOST_WAITING_CHARGES = 5;

  private final PaymentProvider provider;
  private final NotifiedCharges charges;
  private final PaymentCheckQueue checks;
  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;

  /**
   * @param provider o provedor que envia as notificações: só são achados pagamentos feitos com ele
   */
  public DefaultReceivePaymentNotificationUseCase(
      PaymentProvider provider,
      NotifiedCharges charges,
      PaymentCheckQueue checks,
      SystemTenantAccess access,
      TenantTransactionRunner transactions) {
    this.provider = Objects.requireNonNull(provider, "provider");
    this.charges = Objects.requireNonNull(charges, "charges");
    this.checks = Objects.requireNonNull(checks, "checks");
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
  }

  @Override
  public NotificationOutcome execute(PaymentNotification notification) {
    Objects.requireNonNull(notification, "notification");
    return find(notification)
        .map(payment -> writeDown(payment, notification))
        .orElse(NotificationOutcome.UNKNOWN_CHARGE);
  }

  private Optional<DuePayment> find(PaymentNotification notification) {
    return charges
        .paymentOf(provider, notification.charge())
        .or(() -> notification.payment().flatMap(named -> charges.paymentOf(provider, named)));
  }

  /**
   * A cobrança primeiro, e a consulta depois. Um worker que pegou a consulta antes de isto ser
   * confirmado não vê a cobrança, e acha a consulta adiantada quando termina.
   */
  private NotificationOutcome writeDown(DuePayment payment, PaymentNotification notification) {
    TenantContext context = access.contextOf(payment.tenantId());
    return transactions.execute(
        context,
        () -> {
          boolean waiting =
              charges.announce(
                  payment.tenantId(),
                  payment.paymentId(),
                  notification.charge(),
                  MOST_WAITING_CHARGES);
          if (!waiting) {
            return NotificationOutcome.TOO_MANY_CHARGES;
          }
          checks.reopen(payment.tenantId(), payment.paymentId(), PAUSE);
          return NotificationOutcome.RECORDED;
        });
  }
}
