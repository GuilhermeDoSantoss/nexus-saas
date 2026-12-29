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
import com.guilhermedosantoss.nexus.payments.domain.payment.ReceivedMoney;
import com.guilhermedosantoss.nexus.payments.domain.payment.Settlement;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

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
 * money that arrives late is found. A confirmed one is not, because what could change it, a
 * reversal, is not automated ({@code GOV-39}). A payment without a reference cannot be asked about,
 * and neither can one of a provider that is not the one of this environment.
 */
public final class DefaultConfirmPaymentUseCase implements ConfirmPaymentUseCase {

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
    StoredPayment known =
        transactions
            .read(context, () -> store.find(context.tenantId(), id))
            .orElseThrow(PaymentNotFoundException::new);

    return switch (ask(known)) {
      case ChargeObservation.Paid paid ->
          onLocked(context, id, locked -> settle(context, locked, paid.received()));
      case ChargeObservation.Declined declined ->
          onLocked(context, id, locked -> close(context, locked, Payment::decline));
      case ChargeObservation.Canceled canceled ->
          onLocked(
              context,
              id,
              locked -> close(context, locked, payment -> canceled(payment, locked.lockedAt())));
      case ChargeObservation.Pending pending -> ConfirmationOutcome.UNCHANGED;
      case ChargeObservation.Unknown nothing -> ConfirmationOutcome.UNCHANGED;
    };
  }

  /** No transaction is open here. What cannot be asked about is not known. */
  private ChargeObservation ask(StoredPayment known) {
    if (known.payment().status() == PaymentStatus.CONFIRMED) {
      return new ChargeObservation.Unknown();
    }
    return gateway
        .filter(provider -> provider.provider() == known.provider())
        .flatMap(provider -> known.payment().providerReference().map(provider::findCharge))
        .orElseGet(ChargeObservation.Unknown::new);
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
   * A payment that is still {@code CREATED} has just been heard about for the first time: the
   * answer to its creation was lost, and its reference arrived in another way. It is stored as in
   * progress before anything else, because a payment is never confirmed straight from its creation
   * ({@link Payment#settle}) and the history keeps each step.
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
    StoredPayment stored = locked.stored();
    if (stored.payment().status() == PaymentStatus.CONFIRMED) {
      return ConfirmationOutcome.CONTRADICTED;
    }
    Optional<Payment> closed = observation.apply(stored.payment());
    if (closed.isEmpty()) {
      return ConfirmationOutcome.UNCHANGED;
    }
    store(closed.get(), stored);
    record(context, eventOf(closed.get().status()), closed.get().id());
    return ConfirmationOutcome.CLOSED_UNPAID;
  }

  /** An unpaid Pix also ends as canceled at the provider. Past its deadline, it expired. */
  private static Optional<Payment> canceled(Payment payment, Instant now) {
    boolean deadlinePassed =
        payment.expiresAt().filter(deadline -> !now.isBefore(deadline)).isPresent();
    return deadlinePassed ? payment.expire(now) : payment.cancelVerified();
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
