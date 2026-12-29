package com.guilhermedosantoss.nexus.payments.domain.payment;

import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import java.util.Objects;

/**
 * The canonical form of a request to buy a plan: the plan and the payment method, which is all that
 * a person decides.
 *
 * <p><b>What is left out, on purpose.</b> The data of the payer (document, name, protected card): a
 * hash of a personal document is found by trying them all, so storing one would be storing the
 * document (ADR-007, section 10). A repetition of the same attempt with a corrected document is
 * therefore the same request, and gets the payment that already exists; a new attempt sends a new
 * key. The price is left out too: it comes from the catalog, and a request repeated after the
 * catalog changed is still the same request.
 *
 * <p>Changing the form changes the hash of every request already stored: a client that repeats one
 * of them would be told that it reused its key.
 */
public final class PurchaseFingerprint {

  private static final String FORM = "payment.create:v1";

  private PurchaseFingerprint() {}

  /** The fingerprint of buying this plan with this method. */
  public static RequestFingerprint of(PaidPlan plan, PaymentMethod method) {
    Objects.requireNonNull(plan, "plan");
    Objects.requireNonNull(method, "method");
    return RequestFingerprint.of(FORM, plan.name(), method.name());
  }
}
