package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.dto.DuePayment;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges;
import com.guilhermedosantoss.nexus.payments.application.port.NotifiedCharges.AnnouncedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.LocatedCharge;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentCheckQueue.TakenCheck;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentCheck;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Default {@link ReconcilePaymentUseCase}: take the check, ask what there is to ask, and nothing
 * more.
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
 * <p><b>One check, more than one question.</b> Each charge that the provider announced ({@code
 * PAY-05}) is asked about, and then the payment's own. The announced ones come first because of a
 * payment that does not know its charge: one of them may be the one that was lost, and asking about
 * the payment without it could give an unpaid Pix as expired with its money on the way. For the
 * same reason, while such a payment has an announced charge without an answer, its own question is
 * asked only if a person said which charge to ask about, and the clock alone decides nothing. This
 * lasts for a day ({@link PaymentCheck#mayBringMoney}).
 *
 * <p><b>A question that fails does not silence the ones after it</b>: they are about other money.
 * The first failure reaches the caller when all were asked, and the check is not ended.
 *
 * <p><b>What is written after the answers</b>, and is lost without harm, because the payment is
 * then looked at once more:
 *
 * <ul>
 *   <li>that an announced charge was answered about, unless it was announced again meanwhile;
 *   <li>that nothing else is left to find out, for a finished payment whose last look was answered.
 *       It is not written over a check that somebody asked for while we waited: a person may have
 *       just said where the lost charge is, or the provider announced something.
 * </ul>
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
  private final NotifiedCharges announcements;
  private final PaymentStore store;
  private final ConfirmPaymentUseCase confirmation;

  public DefaultReconcilePaymentUseCase(
      SystemTenantAccess access,
      TenantTransactionRunner transactions,
      PaymentCheckQueue checks,
      NotifiedCharges announcements,
      PaymentStore store,
      ConfirmPaymentUseCase confirmation) {
    this.access = Objects.requireNonNull(access, "access");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.checks = Objects.requireNonNull(checks, "checks");
    this.announcements = Objects.requireNonNull(announcements, "announcements");
    this.store = Objects.requireNonNull(store, "store");
    this.confirmation = Objects.requireNonNull(confirmation, "confirmation");
  }

  @Override
  public List<ConfirmationOutcome> execute(DuePayment due) {
    Objects.requireNonNull(due, "due");
    TenantContext context = access.contextOf(due.tenantId());
    return take(context, due).map(questions -> ask(context, due, questions)).orElseGet(List::of);
  }

  /**
   * What is about to be asked.
   *
   * @param at when the check was taken: what is announced after it is not part of this
   * @param check when it is asked again
   * @param announced the charges that the provider announced and has not answered about
   * @param itsOwnToo whether the payment's own charge has to be asked about after those
   * @param knowsItsCharge whether the payment knows which charge is its own
   * @param located which one a person said that it is, for a payment that does not
   */
  private record Questions(
      Instant at,
      PaymentCheck check,
      List<AnnouncedCharge> announced,
      boolean itsOwnToo,
      boolean knowsItsCharge,
      Optional<ProviderReference> located) {}

  private List<ConfirmationOutcome> ask(
      TenantContext context, DuePayment due, Questions questions) {
    Heard heard = new Heard();
    boolean mayHaveAnotherCharge = false;
    for (AnnouncedCharge announced : questions.announced()) {
      boolean answered =
          heard.answerTo(
              () -> askAboutTheAnnounced(context, due, announced.charge(), questions.at()));
      mayHaveAnotherCharge |=
          !answered
              && !questions.knowsItsCharge()
              && PaymentCheck.mayBringMoney(announced.announcedAt(), questions.at());
    }
    if (questions.itsOwnToo() && (questions.located().isPresent() || !mayHaveAnotherCharge)) {
      ConfirmPaymentCommand itsOwn =
          ConfirmPaymentCommand.aboutItsCharge(
              context, due.paymentId(), questions.located(), mayHaveAnotherCharge);
      heard.answerTo(() -> confirmation.execute(itsOwn));
    }
    List<ConfirmationOutcome> outcomes = heard.outcomes();
    PaymentCheck check = questions.check();
    if (check.last() && !outcomes.contains(ConfirmationOutcome.NOT_KNOWN)) {
      transactions.run(context, () -> checks.finish(due.tenantId(), due.paymentId(), check.next()));
    }
    return outcomes;
  }

  /** The answers of one check, and the first failure among its questions. */
  private static final class Heard {

    private final List<ConfirmationOutcome> outcomes = new ArrayList<>();
    private RuntimeException failure;

    /**
     * @return whether the provider said something about what was asked
     */
    boolean answerTo(Supplier<ConfirmationOutcome> question) {
      try {
        ConfirmationOutcome outcome = question.get();
        outcomes.add(outcome);
        return outcome != ConfirmationOutcome.NOT_KNOWN;
      } catch (RuntimeException another) {
        if (failure == null) {
          failure = another;
        } else if (failure != another) {
          failure.addSuppressed(another);
        }
        return false;
      }
    }

    /** What every question changed. Fails if one of them did. */
    List<ConfirmationOutcome> outcomes() {
      if (failure != null) {
        throw failure;
      }
      return List.copyOf(outcomes);
    }
  }

  private ConfirmationOutcome askAboutTheAnnounced(
      TenantContext context, DuePayment due, ProviderReference charge, Instant askedAt) {
    ConfirmationOutcome outcome =
        confirmation.execute(
            ConfirmPaymentCommand.aboutTheAnnounced(context, due.paymentId(), charge));
    if (outcome != ConfirmationOutcome.NOT_KNOWN) {
      transactions.run(
          context, () -> announcements.answered(due.tenantId(), due.paymentId(), charge, askedAt));
    }
    return outcome;
  }

  private Optional<Questions> take(TenantContext context, DuePayment due) {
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

  private Optional<Questions> take(DuePayment due) {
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
    List<AnnouncedCharge> announced = announcements.unanswered(due.tenantId(), due.paymentId());
    Optional<PaymentCheck> check =
        PaymentCheck.after(stored.payment(), since(stored, located, announced), now);
    checks.schedule(due.tenantId(), due.paymentId(), now, check.map(PaymentCheck::next));
    return check.map(next -> questions(stored.payment(), now, next, located, announced));
  }

  private static PaymentCheck.Since since(
      StoredPayment stored, Optional<LocatedCharge> located, List<AnnouncedCharge> announced) {
    return new PaymentCheck.Since(
        stored.createdAt(),
        located.map(LocatedCharge::at),
        announced.stream().map(AnnouncedCharge::announcedAt).max(Comparator.naturalOrder()));
  }

  /**
   * A confirmed payment has nothing of its own to ask: what brought it here is what the provider
   * announced. The payment's own charge is not asked about twice when it is one of the announced.
   */
  private static Questions questions(
      Payment payment,
      Instant now,
      PaymentCheck check,
      Optional<LocatedCharge> located,
      List<AnnouncedCharge> announced) {
    List<ProviderReference> charges = announced.stream().map(AnnouncedCharge::charge).toList();
    Optional<ProviderReference> own = payment.providerReference();
    return new Questions(
        now,
        check,
        announced,
        payment.status() != PaymentStatus.CONFIRMED && own.filter(charges::contains).isEmpty(),
        own.isPresent(),
        located.map(LocatedCharge::charge));
  }
}
