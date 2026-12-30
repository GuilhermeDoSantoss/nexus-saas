package com.guilhermedosantoss.nexus.payments.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.audit.application.usecase.RecordAuditEventUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.dto.PlanOffer;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.IsPaidPlanInForceUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.LockProPlanOfferUseCase;
import com.guilhermedosantoss.nexus.entitlements.application.usecase.RecordEndedPeriodsUseCase;
import com.guilhermedosantoss.nexus.organizations.application.usecase.LockMembershipRoleUseCase;
import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.port.ChargeOutcome;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentGateway;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentProvider;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore;
import com.guilhermedosantoss.nexus.payments.application.port.PaymentStore.StoredPayment;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentStatus;
import com.guilhermedosantoss.nexus.payments.domain.payment.PixCode;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseFingerprint;
import com.guilhermedosantoss.nexus.payments.domain.payment.PurchaseTerms;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.application.usecase.TenantNotFoundException;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Default {@link CreatePaymentUseCase}: three steps, and no database transaction open during the
 * second (ADR-007, section 3).
 *
 * <ol>
 *   <li><b>Store the intention.</b> One transaction decides whether there is something to charge
 *       and commits the payment as {@code CREATED}. If the application dies after this, the payment
 *       is here, and no charge can exist at the provider without a payment that explains it.
 *   <li><b>Ask the provider.</b> It can take seconds. No connection, no lock and no other request
 *       of the organization waits for it.
 *   <li><b>Store the answer.</b> A second transaction moves the payment. An answer that did not
 *       come is stored too, as {@code PROCESSING}, and blocks another charge until it is known.
 * </ol>
 *
 * <p><b>Order inside the first transaction, and why.</b>
 *
 * <ol>
 *   <li>The plan state of the organization is locked and the price is read ({@code entitlements}).
 *       From here on, purchases of the same organization run one after the other.
 *   <li>The key, then the open charge: what already exists is answered or given up.
 *   <li>The new payment is stored.
 *   <li>Only now, is there a paid period in force? Every wait that a confirmation could end is
 *       behind, so the answer is not out of date when it is used ({@link PaymentStore#insert}). If
 *       there is one, everything rolls back.
 *   <li>There is none, so the previous one, if there was one, is over: its end goes to the trail
 *       now, if the platform's routine did not write it yet. The period being bought begins later,
 *       in another transaction ({@link RecordEndedPeriodsUseCase}).
 *   <li>The caller's membership is locked and the permission decided again with the role it holds
 *       now, so somebody who lost it while the request was on its way buys nothing.
 *   <li>The audit events of the payments, last: the charge given up, if there was one, and the new
 *       one.
 * </ol>
 *
 * <p>Locks follow ADR-006: {@code usage}, {@code payments}, the row of a period that ended, {@code
 * memberships}. The second transaction locks one payment only.
 *
 * <p><b>The second transaction does not ask for permission again.</b> The charge was already asked
 * for: whoever has lost the role in the meantime, the platform still has to know what the provider
 * answered.
 */
public final class DefaultCreatePaymentUseCase implements CreatePaymentUseCase {

  /** How long a Pix can be paid ({@code GOV-38}). The provider may answer another deadline. */
  static final Duration PIX_VALIDITY = Duration.ofMinutes(30);

  /**
   * How many times the answer is applied again after another transaction changed the payment first.
   * An open payment changes a few times in its whole life, so a third miss in a row is a defect.
   */
  private static final int STORE_ATTEMPTS = 3;

  private final PermissionGuard guard;
  private final TenantTransactionRunner transactions;
  private final LockProPlanOfferUseCase planOffer;
  private final IsPaidPlanInForceUseCase paidPlanInForce;
  private final RecordEndedPeriodsUseCase endedPeriods;
  private final LockMembershipRoleUseCase membershipRole;
  private final PaymentStore store;
  private final Optional<PaymentGateway> gateway;
  private final RecordAuditEventUseCase audit;

  /**
   * @param gateway the provider of this environment; empty where purchases are not available
   */
  public DefaultCreatePaymentUseCase(
      PermissionGuard guard,
      TenantTransactionRunner transactions,
      LockProPlanOfferUseCase planOffer,
      IsPaidPlanInForceUseCase paidPlanInForce,
      RecordEndedPeriodsUseCase endedPeriods,
      LockMembershipRoleUseCase membershipRole,
      PaymentStore store,
      Optional<PaymentGateway> gateway,
      RecordAuditEventUseCase audit) {
    this.guard = Objects.requireNonNull(guard, "guard");
    this.transactions = Objects.requireNonNull(transactions, "transactions");
    this.planOffer = Objects.requireNonNull(planOffer, "planOffer");
    this.paidPlanInForce = Objects.requireNonNull(paidPlanInForce, "paidPlanInForce");
    this.endedPeriods = Objects.requireNonNull(endedPeriods, "endedPeriods");
    this.membershipRole = Objects.requireNonNull(membershipRole, "membershipRole");
    this.store = Objects.requireNonNull(store, "store");
    this.gateway = Objects.requireNonNull(gateway, "gateway");
    this.audit = Objects.requireNonNull(audit, "audit");
  }

  @Override
  public PaymentDetails execute(CreatePaymentCommand command) {
    Objects.requireNonNull(command, "command");
    guard.require(command.access(), Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    IdempotencyKey key = IdempotencyKey.of(command.idempotencyKey());
    PaymentGateway provider = gateway.orElseThrow(PurchasesUnavailableException::new);

    TenantContext context = command.access().context();
    Purchase purchase =
        transactions.execute(context, () -> start(command, key, provider.provider()));
    StoredPayment current =
        purchase.isNew() ? charge(context, provider, purchase.payment()) : purchase.payment();
    return StoredPaymentDetails.of(current);
  }

  /** What the first transaction found or stored. Only a new payment is asked of the provider. */
  private record Purchase(StoredPayment payment, boolean isNew) {}

  private Purchase start(CreatePaymentCommand command, IdempotencyKey key, PaymentProvider from) {
    TenantContext context = command.access().context();
    PlanOffer offer = planOffer.execute(context);
    RequestFingerprint fingerprint = PurchaseFingerprint.of(command.plan(), command.method());

    Optional<StoredPayment> repeated = store.findByKey(context.tenantId(), key);
    if (repeated.isPresent()) {
      requireStillAllowed(context);
      if (!repeated.get().fingerprint().equals(fingerprint)) {
        throw new PaymentKeyReusedException();
      }
      return new Purchase(repeated.get(), false);
    }

    Optional<StoredPayment> open = store.findOpen(context.tenantId());
    if (open.isPresent() && open.get().payment().method() == command.method()) {
      requireStillAllowed(context);
      return new Purchase(open.get(), false);
    }
    Optional<StoredPayment> givenUp = open.map(this::giveUp);

    // Nobody else creates a payment while the plan state is locked, so nothing can be in the way
    // any more. The constraints of the database still have the last word.
    StoredPayment created =
        store
            .insert(newPayment(command, offer), from, key, fingerprint)
            .orElseThrow(PaymentInProgressException::new);
    if (paidPlanInForce.execute(context)) {
      throw new PaidPlanInForceException();
    }
    endedPeriods.execute(context);
    requireStillAllowed(context);
    givenUp.ifPresent(canceled -> record(context, AuditAction.PAYMENT_CANCELED, canceled));
    record(context, AuditAction.PAYMENT_CREATED, created);
    return new Purchase(created, true);
  }

  private static Payment newPayment(CreatePaymentCommand command, PlanOffer offer) {
    TenantContext context = command.access().context();
    Optional<Instant> deadline =
        command.method().waitsForPayer()
            ? Optional.of(offer.offeredAt().plus(PIX_VALIDITY))
            : Optional.empty();
    return Payment.create(
        context.tenantId(),
        context.identityId(),
        new PurchaseTerms(command.plan(), offer.price(), offer.periodDays()),
        command.method(),
        deadline);
  }

  /**
   * Closes the open charge because the organization chose another method. Only a Pix that waits for
   * the payer: any other one may already have taken the money. The code of the Pix can still be
   * paid at the provider, and the money would then be a divergence, never a second period ({@code
   * GOV-39}).
   */
  private StoredPayment giveUp(StoredPayment open) {
    if (open.payment().status() != PaymentStatus.AWAITING_PAYMENT) {
      throw new PaymentInProgressException();
    }
    Payment canceled = open.payment().giveUp().orElseThrow();
    return store
        .update(canceled, Optional.empty(), open.version())
        // It changed while this request was reading it: it may just have been paid.
        .orElseThrow(PaymentInProgressException::new);
  }

  /** Steps two and three. */
  private StoredPayment charge(
      TenantContext context, PaymentGateway provider, StoredPayment created) {
    ChargeOutcome outcome;
    try {
      outcome = provider.requestCharge(created.payment());
    } catch (RuntimeException defect) {
      // The gateway answers with a value whatever happens at the provider, so this is a defect of
      // ours, and the request fails. But it may have happened after the charge was made: the
      // payment is left in doubt, as with an answer that never came.
      try {
        store(context, created, new ChargeOutcome.Unknown());
      } catch (RuntimeException another) {
        defect.addSuppressed(another);
      }
      throw defect;
    }
    try {
      return store(context, created, outcome);
    } catch (RuntimeException failure) {
      // The general answers of the platform to a failure of the database say that nothing changed.
      // Here something did, at the provider.
      throw new ChargeResultNotStoredException(failure);
    }
  }

  /**
   * Stores what the provider answered. A notification or the reconciliation can change the payment
   * between the read and the write; the answer is then applied to the payment as it is now, because
   * it may carry a reference that nobody else has.
   */
  private StoredPayment store(TenantContext context, StoredPayment created, ChargeOutcome outcome) {
    Optional<PixCode> code =
        outcome instanceof ChargeOutcome.AwaitingPayer waiting
            ? Optional.of(waiting.code())
            : Optional.empty();
    return transactions.execute(
        context,
        () -> {
          for (int attempt = 0; attempt < STORE_ATTEMPTS; attempt++) {
            StoredPayment current =
                store
                    .find(context.tenantId(), created.payment().id())
                    .orElseThrow(() -> new IllegalStateException("The payment is gone"));
            Payment changed = apply(outcome, current.payment());
            boolean codeIsNews =
                code.isPresent() && current.pixCode().isEmpty() && !changed.status().isTerminal();
            if (changed == current.payment() && !codeIsNews) {
              return current;
            }
            Optional<StoredPayment> stored = store.update(changed, code, current.version());
            if (stored.isPresent()) {
              recordOutcome(context, current.payment().status(), stored.get());
              return stored.get();
            }
          }
          throw new IllegalStateException("The payment kept changing while its answer was stored");
        });
  }

  /**
   * The payment after the answer; the same instance when the answer brings nothing new.
   *
   * <p>The answer is the oldest thing that can be known about the charge. Whatever was learned
   * while it travelled came from asking the provider about the charge itself, so an answer that
   * only says "not known yet", or "never made", moves a payment that nobody had heard about, and no
   * other. The reference is worth keeping in every case.
   */
  private static Payment apply(ChargeOutcome outcome, Payment payment) {
    Payment known = outcome.chargeReference().flatMap(payment::identifyAs).orElse(payment);
    if (known.status().isTerminal()) {
      return known;
    }
    boolean unheardOf = known.status() == PaymentStatus.CREATED;
    Optional<Payment> moved =
        switch (outcome) {
          case ChargeOutcome.AwaitingPayer waiting -> known.awaitPayer(waiting.deadline());
          case ChargeOutcome.Declined declined -> known.decline();
          case ChargeOutcome.InProgress progress ->
              unheardOf ? known.startProcessing() : Optional.empty();
          case ChargeOutcome.Unknown doubt ->
              unheardOf ? known.startProcessing() : Optional.empty();
          case ChargeOutcome.NotCreated none ->
              unheardOf ? known.cancelVerified() : Optional.empty();
        };
    return moved.orElse(known);
  }

  /**
   * An answer that ended the payment is an event of the organization; one that left it open is not,
   * and the history of statuses already has it.
   */
  private void recordOutcome(TenantContext context, PaymentStatus before, StoredPayment stored) {
    PaymentStatus now = stored.payment().status();
    if (now == before) {
      return;
    }
    if (now == PaymentStatus.DECLINED) {
      record(context, AuditAction.PAYMENT_DECLINED, stored);
    } else if (now == PaymentStatus.CANCELED) {
      record(context, AuditAction.PAYMENT_CANCELED, stored);
    }
  }

  private void record(TenantContext context, AuditAction action, StoredPayment payment) {
    audit.execute(new AuditRecord(context, action, payment.payment().id().toString()));
  }

  // The role the caller holds now, under a lock held until commit, asked to the matrix again.
  private void requireStillAllowed(TenantContext context) {
    TenantRole role = membershipRole.execute(context).orElseThrow(TenantNotFoundException::new);
    if (!guard.decideForRole(role, Permission.PLAN_SUBSCRIBE, ResourceFacts.none()).allowed()) {
      throw new PermissionDeniedException();
    }
  }
}
