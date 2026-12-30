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
 * Default {@link ReceivePaymentNotificationUseCase}: find the payment, write the charge down, and
 * bring its next check forward, the last two in one short transaction.
 *
 * <p><b>Why the provider is not asked right here.</b> Its answer can take seconds, how long the
 * sender of a notification waits is not published, and a burst of messages would become a burst of
 * questions. The notification would also need its own answer to every failure that the
 * reconciliation already handles: a provider out of reach, two workers with the same payment, an
 * application that stops halfway. So it only says that there is something to ask, and there is one
 * place that asks.
 *
 * <p><b>How the payment is found.</b> By the charge, which is how the platform wrote the
 * association down. When no payment has that charge, by our own identifier: the answer that brought
 * the charge was lost, or has not arrived yet, and this message is the only automatic way to it
 * (ADR-007, section 3). Which one it was changes nothing afterwards: a charge that the payment does
 * not know is only tied to it if the provider, when asked, shows it as belonging to that payment.
 */
public final class DefaultReceivePaymentNotificationUseCase
    implements ReceivePaymentNotificationUseCase {

  /**
   * The shortest pause between two questions about one payment. The provider announces each change
   * of a charge, so two messages a second apart are common, and one question answers both.
   */
  static final Duration PAUSE = Duration.ofSeconds(15);

  /**
   * How many charges of one payment may wait for an answer. A payment has one charge, or two when
   * its creation was repeated and the provider made both. Each one that waits is a question in
   * every check of the payment, and holds the payments behind it.
   */
  static final int MOST_WAITING_CHARGES = 5;

  private final PaymentProvider provider;
  private final NotifiedCharges charges;
  private final PaymentCheckQueue checks;
  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;

  /**
   * @param provider the provider that sends the notifications: only payments made with it are found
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
   * The charge first and the check after it. A worker that took the check before this commits does
   * not see the charge, and finds the check brought forward when it is done.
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
