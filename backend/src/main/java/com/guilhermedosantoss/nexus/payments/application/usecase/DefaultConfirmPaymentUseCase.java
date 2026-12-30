package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.ActivateSubscriptionCommand;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.ActivateSubscriptionUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProjectQuotaUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmPaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.ConfirmationOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeObservation;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentDivergenceLog;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.LockedPayment;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.DivergenceReason;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default {@link ConfirmPaymentUseCase}: read the payment, ask the provider with no transaction
 * open, and apply the answer in one transaction (ADR-007, section 7).
 *
 * <p><b>Order inside that transaction, and why.</b>
 *
 * <ol>
 *   <li>The plan state of the organization is locked, then the payment (ADR-006: {@code usage}
 *       before {@code payments}). Confirmations of the same payment run one after the other, and so
 *       do those of two payments of the same organization, a purchase and a project creation.
 *   <li>The clock is read, with every wait behind: this is the instant of the confirmation and the
 *       first of the period.
 *   <li>The payment, as it is now and not as it was when the provider was asked, says what the
 *       answer does to it. A second confirmation finds it confirmed and does nothing.
 *   <li>The payment is stored, the period begins, the events are recorded. A failure in any of them
 *       undoes the others, and the payment waits for the next time somebody asks.
 * </ol>
 *
 * <p><b>What is asked.</b> A payment that finished without money is asked about too: that is how
 * money that arrives late is found. A confirmed one is asked about only when the provider itself
 * announced something ({@code PAY-05}): what could change it, a reversal, is not automated ({@code
 * GOV-39}), but it has to be noticed. A payment of a provider that is not the one of this
 * environment cannot be asked about.
 *
 * <p><b>A charge that somebody else names</b>, a person or the provider's notification, is only a
 * claim: the provider is asked about it, and what counts is the payment that the answer shows it as
 * belonging to.
 *
 * <ul>
 *   <li>This payment, which does not know its charge because the answer to its creation was lost:
 *       the reference is stored, and the answer applies like any other. A refused card frees the
 *       organization without anybody having to look at the provider's panel.
 *   <li>This payment, which already has another charge: the first one stays, and money of the
 *       second is recorded as what it is. While the second is still being decided, there is no
 *       answer yet.
 *   <li>Another payment: nothing changes here, and another claim may still be right.
 * </ul>
 *
 * <p><b>What an unpaid Pix needs to expire</b> ({@link Payment#unpaidFrom}), so that the
 * organization can buy again. In both cases the time was already over when the question was asked;
 * otherwise a payment made while the answer travelled would be missed.
 *
 * <ul>
 *   <li>With a reference, the provider has to show it as not paid. No answer is not an answer: the
 *       payment stays open and is asked about again.
 *   <li>Without one, there is nothing to ask by, and the clock is enough: the code to pay came in
 *       the same answer that was lost, so nobody ever had it. If money appears anyway, the
 *       notification brings the charge and the money is a divergence. While the provider has not
 *       answered about a charge that it announced, there is something to ask by, and the clock
 *       decides nothing ({@link ConfirmPaymentCommand#mayHaveAnotherCharge}).
 * </ul>
 *
 * <p>A card never expires: the charge happens at once, and it may have been paid (ADR-007, section
 * 3).
 *
 * <p><b>A charge that is still being decided</b> changes nothing. For an open payment that is an
 * answer, since it is asked about again anyway. For one that ended without money it is not, when
 * the provider has just announced the charge: nobody else would look at it, and its money may be on
 * the way.
 */
public final class DefaultConfirmPaymentUseCase implements ConfirmPaymentUseCase {

  private static final Logger LOG = LoggerFactory.getLogger(DefaultConfirmPaymentUseCase.class);

  private final TenantTransactionRunner transactions;
  private final PaymentStore store;
  private final PaymentDivergenceLog divergences;
  private final Optional<PaymentGateway> gateway;
  private final LockProjectQuotaUseCase planState;
  private final ActivateSubscriptionUseCase activation;
  private final RecordAuditEventUseCase audit;

  /**
   * @param gateway the provider of this environment; empty where purchases are not available
   */
  public DefaultConfirmPaymentUseCase(
      TenantTransactionRunner transactions,
      PaymentStore store,
      PaymentDivergenceLog divergences,
      Optional<PaymentGateway> gateway,
      LockProjectQuotaUseCase planState,
      ActivateSubscriptionUseCase activation,
      RecordAuditEventUseCase audit) {
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.store = Objects.requireNonNull(store, "store");
    this.divergences = Objects.requireNonNull(divergences, "divergences");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.planState = Objects.requireNonNull(planState, "planState");
    this.activation = Objects.requireNonNull(activation, "activation");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public ConfirmationOutcome execute(ConfirmPaymentCommand command) {
    Objects.requireNonNull(command, "command");
    TenantContext context = command.context();
    PaymentId id = command.paymentId();
    Optional<ProviderReference> announced = command.notified();
    Known known = transactions.read(context, () -> read(context, id));
    Optional<ProviderReference> own = known.payment().providerReference();
    if (known.payment().status() == PaymentStatus.CONFIRMED && announced.isEmpty()) {
      return ConfirmationOutcome.UNCHANGED;
    }
    Optional<ProviderReference> charge = announced.or(() -> own).or(command::located);
    if (charge.isEmpty()) {
      return withNothingToAskBy(command, known);
    }
    ChargeObservation observed = ask(known, charge.get());
    if (observed instanceof ChargeObservation.Answer answer) {
      if (answer.payment().equals(id)) {
        return apply(command, known, charge.get(), answer);
      }
      if (charge.equals(own)) {
        throw new IllegalArgumentException("The provider shows the charge as of another payment");
      }
      // Not an incident of the platform: somebody named the charge of another payment. Nothing
      // changes here, and this line says why.
      LOG.warn("The charge said to be of payment {} belongs to another payment", id);
    }
    if (own.isEmpty() && announced.isEmpty() && known.timeToPayIsOver()) {
      return withNothingToAskBy(command, known);
    }
    return observed instanceof ChargeObservation.Unknown
        ? ConfirmationOutcome.NOT_KNOWN
        : ConfirmationOutcome.UNCHANGED;
  }

  /** The payment before the provider is asked, and the database's time at that moment. */
  private record Known(StoredPayment stored, Instant at) {

    Payment payment() {
      return stored.payment();
    }

    /** Whether an open Pix can be given as unpaid, if nothing shows it as paid. */
    boolean timeToPayIsOver() {
      return !payment().status().isTerminal() && canBeUnpaid(payment(), at);
    }
  }

  private Known read(TenantContext context, PaymentId id) {
    StoredPayment stored =
        store.find(context.tenantId(), id).orElseThrow(PaymentNotFoundException::new);
    return new Known(stored, store.now());
  }

  /** No transaction is open here. What cannot be asked about is not known. */
  private ChargeObservation ask(Known known, ProviderReference charge) {
    return gateway
        .filter(provider -> provider.provider() == known.stored().provider())
        .map(provider -> provider.findCharge(charge))
        .orElseGet(ChargeObservation.Unknown::new);
  }

  /** Nobody knows which charge to ask about: only the time to pay a Pix can decide something. */
  private ConfirmationOutcome withNothingToAskBy(ConfirmPaymentCommand command, Known known) {
    TenantContext context = command.context();
    return known.timeToPayIsOver() && !command.mayHaveAnotherCharge()
        ? onLocked(context, known.payment().id(), locked -> expireWithoutAsking(context, locked))
        : ConfirmationOutcome.NOT_KNOWN;
  }

  /** Applies what the provider shows about a charge that it says to be of this payment. */
  private ConfirmationOutcome apply(
      ConfirmPaymentCommand command,
      Known known,
      ProviderReference charge,
      ChargeObservation.Answer answer) {
    boolean itsOwn = known.payment().providerReference().filter(charge::equals).isPresent();
    if (itsOwn && answer instanceof ChargeObservation.Pending && !known.timeToPayIsOver()) {
      // What the reconciliation hears most of the time: nothing to write, so nothing to lock.
      return undecided(command, known.payment());
    }
    return onLocked(
        command.context(),
        known.payment().id(),
        locked -> {
          LockedPayment tied = tie(locked, charge);
          return isTheChargeOf(tied, charge)
              ? applyToIts(command, known, tied, answer)
              : applyToASecond(command.context(), tied, answer);
        });
  }

  /** The provider has not decided yet, and it matters whether there is money to wait for. */
  private static ConfirmationOutcome undecided(ConfirmPaymentCommand command, Payment payment) {
    PaymentStatus status = payment.status();
    boolean endedWithoutMoney = status.isTerminal() && status != PaymentStatus.CONFIRMED;
    return command.notified().isPresent() && endedWithoutMoney
        ? ConfirmationOutcome.NOT_KNOWN
        : ConfirmationOutcome.UNCHANGED;
  }

  private ConfirmationOutcome applyToIts(
      ConfirmPaymentCommand command,
      Known known,
      LockedPayment locked,
      ChargeObservation.Answer answer) {
    TenantContext context = command.context();
    return switch (answer) {
      case ChargeObservation.Paid paid -> settle(context, locked, paid.received());
      case ChargeObservation.Declined declined -> close(context, locked, Payment::decline);
      case ChargeObservation.Canceled canceled ->
          close(context, locked, payment -> canceled(payment, locked.lockedAt()));
      case ChargeObservation.Pending pending ->
          known.timeToPayIsOver()
              ? expire(context, locked)
              : undecided(command, locked.stored().payment());
    };
  }

  /**
   * A second charge of a payment that follows another one. Only its money matters here: refused or
   * canceled, it says nothing about the payment. While it may still be paid there is no answer, and
   * it has to be asked about again: nothing else would ever look at it.
   */
  private ConfirmationOutcome applyToASecond(
      TenantContext context, LockedPayment locked, ChargeObservation.Answer answer) {
    return switch (answer) {
      case ChargeObservation.Paid paid -> settle(context, locked, paid.received());
      case ChargeObservation.Declined declined -> ConfirmationOutcome.UNCHANGED;
      case ChargeObservation.Canceled canceled -> ConfirmationOutcome.UNCHANGED;
      case ChargeObservation.Pending pending -> ConfirmationOutcome.NOT_KNOWN;
    };
  }

  /**
   * The payment with the charge that the provider shows as its own. If it already has one, or
   * learned it while we were asking, it keeps that one.
   */
  private LockedPayment tie(LockedPayment locked, ProviderReference charge) {
    Payment payment = locked.stored().payment();
    if (payment.providerReference().isPresent()) {
      return locked;
    }
    Payment identified = payment.identifyAs(charge).orElseThrow();
    return new LockedPayment(store(identified, locked.stored()), locked.lockedAt());
  }

  private static boolean isTheChargeOf(LockedPayment locked, ProviderReference charge) {
    return locked.stored().payment().providerReference().filter(charge::equals).isPresent();
  }

  private ConfirmationOutcome onLocked(
      TenantContext context, PaymentId id, Function<LockedPayment, ConfirmationOutcome> work) {
    return transactions.execute(
        context,
        () -> {
          planState.execute(context);
          LockedPayment locked =
              store
                  .lock(context.tenantId(), id)
                  .orElseThrow(() -> new IllegalStateException("The payment is gone"));
          return work.apply(heard(locked));
        });
  }

  /**
   * A payment that is still {@code CREATED} is one whose creation was never answered. It leaves
   * that state here either because its charge became known in another way, or because it is a Pix
   * whose time is over. It is stored as in progress before anything else: a payment is neither
   * confirmed nor expired straight from its creation, and the history keeps each step.
   */
  private LockedPayment heard(LockedPayment locked) {
    StoredPayment stored = locked.stored();
    if (stored.payment().status() != PaymentStatus.CREATED) {
      return locked;
    }
    Payment processing = stored.payment().startProcessing().orElseThrow();
    return new LockedPayment(store(processing, stored), locked.lockedAt());
  }

  private ConfirmationOutcome settle(
      TenantContext context, LockedPayment locked, ReceivedMoney received) {
    return switch (locked.stored().payment().settle(received, locked.lockedAt())) {
      case Settlement.Confirmed confirmed -> {
        store(confirmed.payment(), locked.stored());
        yield activate(context, confirmed.payment(), received);
      }
      case Settlement.AlreadyConfirmed repeated -> ConfirmationOutcome.UNCHANGED;
      case Settlement.Divergent divergent ->
          register(context, divergent)
              ? ConfirmationOutcome.DIVERGENCE_RECORDED
              : ConfirmationOutcome.UNCHANGED;
    };
  }

  private ConfirmationOutcome activate(
      TenantContext context, Payment confirmed, ReceivedMoney received) {
    boolean activated =
        activation.execute(
            new ActivateSubscriptionCommand(
                context,
                confirmed.id().value(),
                confirmed.confirmedAt().orElseThrow(),
                confirmed.terms().periodDays()));
    record(context, AuditAction.PAYMENT_CONFIRMED, confirmed.id());
    if (activated) {
      return ConfirmationOutcome.ACTIVATED;
    }
    register(context, new Settlement.Divergent(DivergenceReason.DUPLICATE_PAYMENT, received));
    return ConfirmationOutcome.CONFIRMED_WITHOUT_PERIOD;
  }

  /**
   * The provider shows the same money every time it is asked, so only the first time is an event.
   *
   * @return whether it is the first time
   */
  private boolean register(TenantContext context, Settlement.Divergent divergent) {
    boolean isNew = divergences.register(context.tenantId(), divergent);
    if (isNew) {
      record(context, AuditAction.PAYMENT_DIVERGENCE_DETECTED, divergent.received().payment());
    }
    return isNew;
  }

  private ConfirmationOutcome close(
      TenantContext context,
      LockedPayment locked,
      Function<Payment, Optional<Payment>> observation) {
    Payment payment = locked.stored().payment();
    if (payment.status() == PaymentStatus.CONFIRMED) {
      // The money may be leaving, and nothing else tells anybody about it. It is written here, and
      // not by who receives the outcome: by then the question may be marked as answered, and a
      // failure in between would leave no trace of the only answer.
      LOG.warn(
          "Payment {} is confirmed here and refused or canceled at the provider", payment.id());
      return ConfirmationOutcome.CONTRADICTED;
    }
    return finish(context, locked, observation.apply(payment));
  }

  /** Stores the payment that ended without money; empty when it had already ended. */
  private ConfirmationOutcome finish(
      TenantContext context, LockedPayment locked, Optional<Payment> closed) {
    if (closed.isEmpty()) {
      return ConfirmationOutcome.UNCHANGED;
    }
    store(closed.get(), locked.stored());
    record(context, eventOf(closed.get().status()), closed.get().id());
    return ConfirmationOutcome.CLOSED_UNPAID;
  }

  /** An unpaid Pix also ends as canceled at the provider. Past its deadline, it expired. */
  private static Optional<Payment> canceled(Payment payment, Instant now) {
    boolean deadlinePassed =
        payment.expiresAt().filter(deadline -> !now.isBefore(deadline)).isPresent();
    return deadlinePassed ? payment.expire(now) : payment.cancelVerified();
  }

  /** The reference may have been stored while we were deciding, and then there is what to ask. */
  private ConfirmationOutcome expireWithoutAsking(TenantContext context, LockedPayment locked) {
    return locked.stored().payment().providerReference().isPresent()
        ? ConfirmationOutcome.NOT_KNOWN
        : expire(context, locked);
  }

  /**
   * Gives a Pix as unpaid, if that still holds for the payment as it is now: its deadline may have
   * been replaced, and it may even have been confirmed, by a newer answer than ours.
   */
  private ConfirmationOutcome expire(TenantContext context, LockedPayment locked) {
    Payment payment = locked.stored().payment();
    return finish(
        context,
        locked,
        canBeUnpaid(payment, locked.lockedAt())
            ? payment.expire(locked.lockedAt())
            : Optional.empty());
  }

  private static boolean canBeUnpaid(Payment payment, Instant now) {
    return payment.unpaidFrom().filter(moment -> !now.isBefore(moment)).isPresent();
  }

  private static AuditAction eventOf(PaymentStatus unpaid) {
    return switch (unpaid) {
      case DECLINED -> AuditAction.PAYMENT_DECLINED;
      case EXPIRED -> AuditAction.PAYMENT_EXPIRED;
      case CANCELED -> AuditAction.PAYMENT_CANCELED;
      case CREATED, AWAITING_PAYMENT, PROCESSING, CONFIRMED ->
          throw new IllegalStateException("The payment did not end without money");
    };
  }

  private StoredPayment store(Payment changed, StoredPayment read) {
    return store
        .update(changed, Optional.empty(), read.version())
        .orElseThrow(() -> new IllegalStateException("A locked payment was changed by another"));
  }

  private void record(TenantContext context, AuditAction action, PaymentId payment) {
    audit.execute(AuditRecord.bySystem(context, action, payment.toString()));
  }
}
