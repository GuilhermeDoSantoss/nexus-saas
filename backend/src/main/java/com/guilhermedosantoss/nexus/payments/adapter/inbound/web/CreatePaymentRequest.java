package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Body of {@code POST .../payments} (PAY-03): {@code {"plan": "PRO", "method": "PIX"}}. What to buy
 * and how to pay, and nothing else.
 *
 * <p><b>Why this body, unlike the others, refuses what it does not know.</b> A field ignored in
 * silence is harmless in a project. Here it could be the number of a card, sent by a page that was
 * written wrongly or tampered with, and ignoring it would let the page keep sending it. The request
 * is refused with {@code payment.unexpected_field}, and only the fact is kept: neither the name nor
 * the value is stored, logged or repeated ({@code GOV-19}).
 *
 * <p><b>Except the price.</b> The names in {@link #PRICE_FIELDS} are ignored, because the answer
 * already says how much was charged: the price of the catalog, whatever the request claimed
 * (FR-PAY-02).
 *
 * <p>A class and not a record because a record has no place for a field that is not kept.
 */
public final class CreatePaymentRequest {

  /** What a page could send about the price. The catalog is the only one that says it. */
  private static final Set<String> PRICE_FIELDS =
      Set.of("amount", "amountCents", "price", "currency", "periodDays");

  @NotNull
  @Size(max = 32)
  private final String plan;

  @NotNull
  @Size(max = 32)
  private final String method;

  private boolean unexpectedField;

  @JsonCreator
  public CreatePaymentRequest(
      @JsonProperty("plan") String plan, @JsonProperty("method") String method) {
    this.plan = plan;
    this.method = method;
  }

  @JsonAnySetter
  void unknownField(String name, Object ignoredValue) {
    if (!PRICE_FIELDS.contains(name)) {
      unexpectedField = true;
    }
  }

  @Schema(example = "PRO")
  public String getPlan() {
    return plan;
  }

  @Schema(example = "PIX")
  public String getMethod() {
    return method;
  }

  /** The plan to buy; the caller has checked {@link #requireOnlyKnownFields()}. */
  PaidPlan paidPlan() {
    return constant(PaidPlan.values(), plan, InvalidPurchasePlanException::new);
  }

  PaymentMethod paymentMethod() {
    return constant(PaymentMethod.values(), method, InvalidPaymentMethodException::new);
  }

  /**
   * Before the plan and the method are read, so that a request with card data is answered about
   * that and not about their values. A request without a plan or a method was refused before this,
   * by the validation of the body, and its card data was not read either.
   */
  void requireOnlyKnownFields() {
    if (unexpectedField) {
      throw new UnexpectedPaymentFieldException();
    }
  }

  // The exact name. The rejected value is never repeated.
  private static <E extends Enum<E>> E constant(
      E[] values, String name, Supplier<RuntimeException> otherwise) {
    return Arrays.stream(values)
        .filter(value -> value.name().equals(name))
        .findFirst()
        .orElseThrow(otherwise);
  }
}
