package com.guilhermedosantoss.nexus.payments.application.port;

import com.guilhermedosantoss.nexus.payments.domain.payment.Payment;
import com.guilhermedosantoss.nexus.payments.domain.payment.ProviderReference;

/**
 * The payment provider, in the terms of this product (ADR-007, section 1). Nothing of the provider
 * crosses this port: no name of a field, no status of theirs, no error code. That is what lets the
 * deterministic provider of the laboratory and the real one be exchanged by configuration.
 *
 * <p><b>Never called inside a database transaction.</b> The provider can take seconds, and a
 * connection and row locks would wait with it. The caller commits the payment first, calls, and
 * stores the answer in another transaction.
 *
 * <p><b>Contract of every implementation.</b>
 *
 * <ul>
 *   <li>It answers within a bounded time. What can go wrong at the provider is a value of the
 *       result, never an exception; an exception is a defect of the implementation.
 *   <li>It keeps the data of the payer and of the card in memory for the length of the call, and
 *       never logs them ({@code GOV-19}).
 *   <li>A status or a body that it does not recognize is unknown, never an approval and never a
 *       refusal.
 * </ul>
 */
public interface PaymentGateway {

  /** Which provider this is; stored with the payment, so that no other is ever asked about it. */
  PaymentProvider provider();

  /**
   * Asks the provider for the charge of a payment that is already stored.
   *
   * <p>The identifier of the payment goes along as our reference, and the idempotency key at the
   * provider derives from it, so asking twice for the same payment is asking for the same charge.
   * Whether a call that got no answer may be repeated, and how many times, is decided inside the
   * implementation, because only it knows what was proven about that provider. <strong>The caller
   * never repeats the call.</strong>
   *
   * @param payment the payment, just created: what to charge, how, and until when
   */
  ChargeOutcome requestCharge(Payment payment);

  /**
   * Asks the provider what happened to a charge. It can be repeated: it changes nothing there.
   *
   * @param reference the charge, as this same provider named it
   */
  ChargeObservation findCharge(ProviderReference reference);
}
