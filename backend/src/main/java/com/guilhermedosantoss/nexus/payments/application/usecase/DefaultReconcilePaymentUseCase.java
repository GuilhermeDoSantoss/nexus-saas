package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.LocatedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.TakenCheck;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentCheck;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link ReconcilePaymentUseCase}: take the check, ask, and nothing more.
 *
 * <p><b>The next check is written down before the provider is asked</b>, in a short transaction of
 * its own. Whatever happens afterwards (the application stops, the provider does not answer, the
 * database refuses the result), the payment is asked about again at that time, and nobody has to
 * release anything. The opposite order would leave a payment that always fails being asked about
 * without a pause, ahead of all the others.
 *
 * <p>When that transaction itself fails, for example because the stored payment cannot be read,
 * nothing was written down and the payment would come first in every round. It is put off for
 * {@link #PAUSE_AFTER_FAILURE} without being read, and the failure still reaches the caller.
 *
 * <p>It also bounds what two workers can do: the one that arrives second finds the check already
 * moved. A worker still waiting for its answer when the next check comes does not stop another from
 * asking as well: both answers are applied under the locks of the confirmation, and one period
 * begins ({@link ConfirmPaymentUseCase}).
 *
 * <p>The one thing written after the answer is that nothing else is left to find out, for a payment
 * that ended without money and whose last look was answered. It is lost without harm: the payment
 * is looked at once more. It is not written over a check that somebody asked for while we waited: a
 * person may have just said where the lost charge is.
 */
public final class DefaultReconcilePaymentUseCase implements ReconcilePaymentUseCase {

  /**
   * How long a payment whose check could not be taken waits. Short, because the cause may have been
   * a moment of the database; long enough for the payments behind it to have their turn.
   */
  static final Duration PAUSE_AFTER_FAILURE = Duration.ofMinutes(1);

  private final SystemTenantAccess access;
  private final TenantTransactionRunner transactions;
  private final PaymentCheckQueue checks;
  private final PaymentStore store;
  private final ConfirmPaymentUseCase confirmation;

  public DefaultReconcilePaymentUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      PaymentCheckQueue checks,
      PaymentStore store,
      ConfirmPaymentUseCase confirmation) {
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.checks = Objects.requireNonNull(checks, "checks");
    this.store = Objects.requireNonNull(store, "store");
    this.confirmation = Objects.requireNonNull(confirmation, "confirmation");
  }

  @Override
  public Optional<ConfirmationOutcome> execute(DuePayment due) {
    Objects.requireNonNull(due, "due");
    TenantContext context = access.contextOf(due.tenantId());
    return take(context, due).map(question -> ask(context, due, question));
  }

  /**
   * What is about to be asked.
   *
   * @param check when it is asked again
   * @param located the charge to ask about, when the payment does not know its own
   */
  private record Question(PaymentCheck check, Optional<ProviderReference> located) {}

  private ConfirmationOutcome ask(TenantContext context, DuePayment due, Question question) {
    ConfirmationOutcome outcome =
        confirmation.execute(
            new ConfirmPaymentCommand(context, due.paymentId(), question.located()));
    PaymentCheck check = question.check();
    if (check.last() && outcome != ConfirmationOutcome.NOT_KNOWN) {
      transactions.run(context, () -> checks.finish(due.tenantId(), due.paymentId(), check.next()));
    }
    return outcome;
  }

  private Optional<Question> take(TenantContext context, DuePayment due) {
    try {
      return transactions.execute(context, () -> take(due));
    } catch (RuntimeException failure) {
      putOff(context, due, failure);
      throw failure;
    }
  }

  /** The first failure is the one that explains what happened; a second one goes along with it. */
  private void putOff(TenantContext context, DuePayment due, RuntimeException failure) {
    try {
      transactions.run(
          context, () -> checks.putOff(due.tenantId(), due.paymentId(), PAUSE_AFTER_FAILURE));
    } catch (RuntimeException another) {
      failure.addSuppressed(another);
    }
  }

  private Optional<Question> take(DuePayment due) {
    Optional<TakenCheck> taken = checks.take(due.tenantId(), due.paymentId());
    if (taken.isEmpty()) {
      return Optional.empty();
    }
    Instant now = taken.get().at();
    Optional<LocatedCharge> located = taken.get().located();
    StoredPayment stored =
        store
            .find(due.tenantId(), due.paymentId())
            .orElseThrow(() -> new IllegalStateException("The payment is gone"));
    Optional<PaymentCheck> check =
        PaymentCheck.after(
            stored.payment(), stored.createdAt(), located.map(LocatedCharge::at), now);
    checks.schedule(due.tenantId(), due.paymentId(), now, check.map(PaymentCheck::next));
    return check.map(next -> new Question(next, located.map(LocatedCharge::charge)));
  }
}
