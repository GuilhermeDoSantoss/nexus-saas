package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import java.time.Duration;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link GetPaymentUseCase}: the permission first, before any connection is taken, then one
 * statement in a read-only tenant transaction.
 *
 * <p><b>Reading a payment without an outcome also says that somebody is waiting for it</b> ({@code
 * PAY-06}). The reader never waits for the provider, and never decides how often it is asked: the
 * next check of the reconciliation comes sooner, and a page that asks every second changes nothing
 * more than one that asks every {@link #PAUSE}. Saying it is a courtesy: when it fails, the reader
 * still receives the payment that was read.
 */
public final class DefaultGetPaymentUseCase implements GetPaymentUseCase {

  /**
   * The shortest time between two questions to the provider about the same payment, however many
   * people and pages are waiting for it. A payer who has just paid waits about this long.
   */
  static final Duration PAUSE = Duration.ofSeconds(15);

  private static final Logger LOG = LoggerFactory.getLogger(DefaultGetPaymentUseCase.class);

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final PaymentStore store;
  private final PaymentCheckQueue checks;

  public DefaultGetPaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentCheckQueue checks) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.store = Objects.requireNonNull(store, "store");
    this.checks = Objects.requireNonNull(checks, "checks");
  }

  @Override
  public PaymentDetails execute(GetPaymentQuery query) {
    Objects.requireNonNull(query, "query");
    guard.require(query.access(), Permission.PAYMENT_READ, ResourceFacts.none());
    TenantContext context = query.access().context();
    StoredPayment found =
        transactions
            .read(context, () -> store.find(context.tenantId(), query.paymentId()))
            .orElseThrow(PaymentNotFoundException::new);
    if (!found.payment().status().isTerminal()) {
      askSooner(context, query.paymentId());
    }
    return StoredPaymentDetails.of(found);
  }

  /**
   * Nothing is lost when this fails, so the failure is reported and goes no further: the payment
   * keeps the check that it already had.
   */
  private void askSooner(TenantContext context, PaymentId payment) {
    try {
      transactions.run(context, () -> checks.bringForward(context.tenantId(), payment, PAUSE));
    } catch (RuntimeException failure) {
      LOG.warn("The next check of payment {} could not be brought forward", payment, failure);
    }
  }
}
