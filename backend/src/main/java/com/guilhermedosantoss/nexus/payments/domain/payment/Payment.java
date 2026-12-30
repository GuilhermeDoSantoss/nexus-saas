package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One charge for the paid plan ({@code PAY-01}, ADR-007). Immutable: every change returns a new
 * payment, or nothing when there is nothing to change, so that a repeated or late observation of
 * the provider does not write the payment again.
 *
 * <p><b>Observations and requests are different things.</b> What the provider shows arrives in any
 * order: the notification of a payment may be handled before the answer that created the charge. An
 * observation about a finished payment is therefore no change ({@link #awaitPayer}, {@link
 * #startProcessing}, {@link #decline}, {@link #cancelVerified}, {@link #expire}), with one
 * exception: a refusal or a cancellation of a <em>confirmed</em> payment is not an old message, it
 * is the money leaving, and it is never absorbed in silence. A request of a person ({@link
 * #giveUp}) is answered: when it cannot be done, it is refused.
 *
 * <p><b>Invariants kept here.</b>
 *
 * <ul>
 *   <li>A payment belongs to one organization for life and remembers who asked for it, what was
 *       bought and for how much. None of that changes after it is created.
 *   <li>The status only moves along the transitions of {@link PaymentStatus}. A terminal status is
 *       never left, whatever arrives later and in whatever order.
 *   <li>The only way to {@link PaymentStatus#CONFIRMED} is {@link #settle}, with the exact amount
 *       and currency, shown by the provider for this very payment and this very charge.
 *   <li>Only a Pix waits for the payer and only a Pix expires ({@link
 *       PaymentMethod#waitsForPayer}). It has a deadline from the start, the one asked of the
 *       provider, and the one that counts is the one the provider answers ({@link #awaitPayer}).
 *   <li>A payment is one charge at the provider: once its reference is known, it is never replaced.
 *   <li>A person can only give up a charge that certainly was not paid yet ({@link #giveUp}). A
 *       charge whose result is unknown is closed by what the provider shows, never by a wish.
 * </ul>
 *
 * <p><b>Invariants kept elsewhere, on purpose.</b> Who may ask for a charge (the permission
 * matrix), that an organization has one open charge at a time and that the same request does not
 * create two (constraints of the database, which see every payment and every concurrent request),
 * and that one payment buys one period ({@code entitlements}, in the transaction that confirms).
 *
 * <p>The data of the payer (document, name, card) is not here because it is never stored ({@code
 * GOV-19}). The instants come from the caller, which reads them from the database clock.
 */
public final class Payment {

  /**
   * How long after its deadline a Pix without payment is taken as unpaid ({@link #unpaidFrom}).
   * Somebody can pay in the last second, and the provider needs a moment to show it; two minutes
   * also cover a small difference between its clock and ours. For the organization, which waits to
   * be able to buy again, they are nothing next to the validity of the code.
   */
  static final Duration UNPAID_MARGIN = Duration.ofMinutes(2);

  private final TenantId tenantId;
  private final PaymentId id;
  private final IdentityId requestedBy;
  private final PurchaseTerms terms;
  private final PaymentMethod method;
  private final PaymentStatus status;
  private final Instant expiresAt;
  private final ProviderReference providerReference;
  private final Instant confirmedAt;

  private Payment(
      TenantId tenantId,
      PaymentId id,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      PaymentStatus status,
      Instant expiresAt,
      ProviderReference providerReference,
      Instant confirmedAt) {
    this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
    this.id = Objects.requireNonNull(id, "id");
    this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy");
    this.terms = Objects.requireNonNull(terms, "terms");
    this.method = Objects.requireNonNull(method, "method");
    this.status = Objects.requireNonNull(status, "status");
    this.expiresAt = expiresAt;
    this.providerReference = providerReference;
    this.confirmedAt = confirmedAt;

    boolean awaiting = status == PaymentStatus.AWAITING_PAYMENT;
    boolean confirmed = status == PaymentStatus.CONFIRMED;
    boolean expired = status == PaymentStatus.EXPIRED;
    require(method.waitsForPayer() == (expiresAt != null), "A Pix, and only a Pix, has a deadline");
    require(
        method.waitsForPayer() || !(awaiting || expired),
        "A card neither waits for the payer nor expires");
    require(
        providerReference != null || !(awaiting || confirmed),
        "A charge that can be paid, or was, has a reference at the provider");
    require(
        confirmed == (confirmedAt != null),
        "A confirmed payment, and only it, has the instant of its confirmation");
  }

  private static void require(boolean condition, String rule) {
    if (!condition) {
      throw new IllegalStateException(rule);
    }
  }

  /**
   * A new payment, {@link PaymentStatus#CREATED}, with a fresh identifier. It exists before the
   * provider is called, so that a failure never leaves a charge there that nobody knows here.
   *
   * @param expiresAt the deadline to ask of the provider for a Pix; empty for a card
   */
  public static Payment create(
      TenantId tenantId,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      Optional<Instant> expiresAt) {
    return new Payment(
        tenantId,
        PaymentId.generate(),
        requestedBy,
        terms,
        method,
        PaymentStatus.CREATED,
        expiresAt.orElse(null),
        null,
        null);
  }

  /** A payment as stored; the constructor checks the invariants again. */
  public static Payment stored(
      TenantId tenantId,
      PaymentId id,
      IdentityId requestedBy,
      PurchaseTerms terms,
      PaymentMethod method,
      PaymentStatus status,
      Optional<Instant> expiresAt,
      Optional<ProviderReference> providerReference,
      Optional<Instant> confirmedAt) {
    return new Payment(
        tenantId,
        id,
        requestedBy,
        terms,
        method,
        status,
        expiresAt.orElse(null),
        providerReference.orElse(null),
        confirmedAt.orElse(null));
  }

  /**
   * The payment with the reference that the provider gave to its charge, or empty when it already
   * has it.
   *
   * <p>Not a transition, and accepted in every status: when the answer to the creation is lost, the
   * reference arrives later, with a notification or because a person located the charge, and by
   * then the payment may even have expired. It is still needed, to ask the provider whether money
   * arrived.
   *
   * <p>The caller has checked that the provider shows this payment as the owner of the charge. A
   * wrong reference bound here cannot confirm the payment, because {@link #settle} checks the owner
   * again, but it would hide the right one.
   *
   * @throws IllegalStateException if the payment has another reference. The first one stays; money
   *     of the other charge goes through {@link #settle}, which reports it
   */
  public Optional<Payment> identifyAs(ProviderReference reference) {
    Objects.requireNonNull(reference, "reference");
    if (reference.equals(providerReference)) {
      return Optional.empty();
    }
    require(providerReference == null, "The payment already has another charge at the provider");
    return Optional.of(with(status, expiresAt, reference, confirmedAt));
  }

  /**
   * The Pix exists at the provider and waits for the payer; empty when that is already known, or
   * when the payment is finished.
   *
   * @param deadline until when the provider says that it can be paid. It replaces the one that was
   *     asked for: with a shorter deadline here, the organization would be free to start another
   *     charge while the code of this one could still be paid
   * @throws IllegalStateException for a card, or for a Pix whose reference is not known
   */
  public Optional<Payment> awaitPayer(Instant deadline) {
    Objects.requireNonNull(deadline, "deadline");
    if (status == PaymentStatus.AWAITING_PAYMENT) {
      return deadline.equals(expiresAt)
          ? Optional.empty()
          : Optional.of(with(status, deadline, providerReference, confirmedAt));
    }
    return observe(PaymentStatus.AWAITING_PAYMENT)
        .map(waiting -> waiting.with(waiting.status, deadline, providerReference, confirmedAt));
  }

  /**
   * The result is not known yet, or not known any more; empty when that is already so, or when the
   * payment is finished. Until the result is known, the organization cannot start another charge:
   * the alternative would be to charge twice.
   */
  public Optional<Payment> startProcessing() {
    return observe(PaymentStatus.PROCESSING);
  }

  /**
   * The provider or the bank refused the charge; empty when the payment was already closed without
   * money.
   *
   * @throws InvalidPaymentTransitionException if the payment is confirmed
   */
  public Optional<Payment> decline() {
    return observe(PaymentStatus.DECLINED);
  }

  /**
   * The provider shows the charge as canceled, or it is proven that it was never made there; empty
   * when the payment was already closed without money, which is what happens when the provider
   * cancels a Pix that already expired here.
   *
   * <p>Never the answer to a doubt: a charge whose result is unknown may have been paid, and
   * closing it frees the organization to start another one.
   *
   * @throws InvalidPaymentTransitionException if the payment is confirmed: that is a reversal, with
   *     a treatment of its own (ADR-012)
   */
  public Optional<Payment> cancelVerified() {
    return observe(PaymentStatus.CANCELED);
  }

  /**
   * The organization does not want this charge any more; empty when it is already canceled.
   *
   * <p>Only a Pix that waits for the payer can be given up. With any other status the result is
   * either known or unknown, and neither is changed by wanting it: a card in {@link
   * PaymentStatus#PROCESSING} given up here and charged there would be paid twice. The code of the
   * Pix may still be paid at the provider; {@link #settle} then reports the money as late.
   *
   * @throws InvalidPaymentTransitionException if the payment is not waiting for the payer
   */
  public Optional<Payment> giveUp() {
    if (status == PaymentStatus.CANCELED) {
      return Optional.empty();
    }
    if (status != PaymentStatus.AWAITING_PAYMENT) {
      throw new InvalidPaymentTransitionException();
    }
    return Optional.of(with(PaymentStatus.CANCELED, expiresAt, providerReference, confirmedAt));
  }

  /**
   * The deadline passed without payment; empty when the payment is already finished.
   *
   * <p>The clock alone does not know whether the Pix was paid. When the reference is known, the
   * caller asks the provider first, and only expires what the provider does not show as paid;
   * otherwise money that arrived in time would be reported as late. Unless the provider itself says
   * that the charge is over, the caller also waits for {@link #unpaidFrom}.
   *
   * @param now the current instant, which must not be before the deadline: until then the payer can
   *     still pay
   * @throws InvalidPaymentTransitionException if the payment never heard from the provider
   * @throws IllegalStateException for a card that is not finished, or before the deadline
   */
  public Optional<Payment> expire(Instant now) {
    Objects.requireNonNull(now, "now");
    Optional<Payment> expired = observe(PaymentStatus.EXPIRED);
    require(expired.isEmpty() || !now.isBefore(expiresAt), "The payment can still be paid");
    return expired;
  }

  /**
   * Compares the money that the provider shows as received with this charge, and says what it does
   * to the payment ({@link Settlement}). This is the only way to a confirmed payment.
   *
   * <p>Money of a second charge made for this same payment is reported before anything else,
   * whatever the status and the amount: it happens when the creation is repeated and the provider
   * makes two charges, and the one that is not ours to follow has to go back.
   *
   * <p>Money for a charge closed without payment is late whatever its amount, because none of it
   * will buy anything. For the others the amount must be the exact price: less is not a payment,
   * and more is somebody's money that has to go back. A payment already confirmed is compared too,
   * so that a provider that starts showing another amount is noticed instead of being taken for a
   * repetition.
   *
   * <p>A charge that is still open here is confirmed even after its deadline: the provider accepted
   * the money, and the deadline exists to stop waiting, not to refuse it.
   *
   * <p>The caller registers what it heard before settling, in the same transaction: the reference
   * ({@link #identifyAs}) and, for a payment that is still {@link PaymentStatus#CREATED} because
   * the notification came before the answer, {@link #startProcessing}. The exceptions below are
   * defects of the caller, not situations of the customer.
   *
   * @param received what the provider showed, when asked about the charge
   * @param now the instant of the confirmation, when the period bought begins
   * @throws InvalidPaymentTransitionException if the payment is still {@link PaymentStatus#CREATED}
   * @throws IllegalArgumentException if the money is of another payment
   * @throws IllegalStateException if the reference of this payment is not known
   */
  public Settlement settle(ReceivedMoney received, Instant now) {
    Objects.requireNonNull(received, "received");
    Objects.requireNonNull(now, "now");
    if (!received.payment().equals(id)) {
      throw new IllegalArgumentException("The money received is of another payment");
    }
    require(providerReference != null, "The charge of this payment is not known");
    if (!received.reference().equals(providerReference)) {
      return new Settlement.Divergent(DivergenceReason.ANOTHER_CHARGE, received);
    }
    boolean confirmed = status == PaymentStatus.CONFIRMED;
    if (status.isTerminal() && !confirmed) {
      return new Settlement.Divergent(DivergenceReason.LATE_PAYMENT, received);
    }
    if (!confirmed && !status.allowsTransitionTo(PaymentStatus.CONFIRMED)) {
      throw new InvalidPaymentTransitionException();
    }
    if (!received.amount().equals(terms.price())) {
      return new Settlement.Divergent(DivergenceReason.AMOUNT_MISMATCH, received);
    }
    return confirmed
        ? new Settlement.AlreadyConfirmed()
        : new Settlement.Confirmed(
            with(PaymentStatus.CONFIRMED, expiresAt, providerReference, now));
  }

  /**
   * Takes an observation along the state machine. Private: every caller says what was seen, and a
   * confirmation can only be asked for with the money in hand.
   */
  private Optional<Payment> observe(PaymentStatus next) {
    boolean moneyLeaving =
        status == PaymentStatus.CONFIRMED
            && (next == PaymentStatus.DECLINED || next == PaymentStatus.CANCELED);
    if (next == status || (status.isTerminal() && !moneyLeaving)) {
      return Optional.empty();
    }
    if (!status.allowsTransitionTo(next)) {
      throw new InvalidPaymentTransitionException();
    }
    return Optional.of(with(next, expiresAt, providerReference, confirmedAt));
  }

  /** The same purchase; only what the life of a charge changes is a parameter. */
  private Payment with(
      PaymentStatus newStatus,
      Instant newExpiresAt,
      ProviderReference newReference,
      Instant newConfirmedAt) {
    return new Payment(
        tenantId,
        id,
        requestedBy,
        terms,
        method,
        newStatus,
        newExpiresAt,
        newReference,
        newConfirmedAt);
  }

  public TenantId tenantId() {
    return tenantId;
  }

  public PaymentId id() {
    return id;
  }

  /** The person who asked for the charge, an OWNER at that moment. */
  public IdentityId requestedBy() {
    return requestedBy;
  }

  public PurchaseTerms terms() {
    return terms;
  }

  public PaymentMethod method() {
    return method;
  }

  public PaymentStatus status() {
    return status;
  }

  /** Until when a Pix can be paid; empty for a card. */
  public Optional<Instant> expiresAt() {
    return Optional.ofNullable(expiresAt);
  }

  /**
   * From when a Pix that is not shown as paid can be given as unpaid: its deadline and a margin.
   * Empty for a card, which no passage of time closes: it may have been charged.
   */
  public Optional<Instant> unpaidFrom() {
    return expiresAt().map(deadline -> deadline.plus(UNPAID_MARGIN));
  }

  /** The charge at the provider; empty until the provider is heard. */
  public Optional<ProviderReference> providerReference() {
    return Optional.ofNullable(providerReference);
  }

  /** When the payment was confirmed; empty unless it is {@link PaymentStatus#CONFIRMED}. */
  public Optional<Instant> confirmedAt() {
    return Optional.ofNullable(confirmedAt);
  }
}
