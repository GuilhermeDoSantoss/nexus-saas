package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * The body of a purchase as Jackson reads it (PAY-03): what is ignored, what is refused, and that
 * nothing sent by mistake stays in the object.
 */
class CreatePaymentRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String CARD_NUMBER = "4111111111111111";

  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void thePlanAndTheMethodAreRead(PaymentMethod method) {
    CreatePaymentRequest request = read("{\"plan\":\"PRO\",\"method\":\"" + method.name() + "\"}");

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThat(request.paidPlan()).isEqualTo(PaidPlan.PRO);
    assertThat(request.paymentMethod()).isEqualTo(method);
  }

  /** FR-PAY-02: a price in the request changes nothing, and is not an error either. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"amount\":0.01",
        "\"amountCents\":1",
        "\"price\":{\"cents\":1}",
        "\"currency\":\"USD\"",
        "\"periodDays\":3650"
      })
  void aPriceIsIgnored(String field) {
    CreatePaymentRequest request = read("{\"plan\":\"PRO\"," + field + ",\"method\":\"PIX\"}");

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
  }

  /** GOV-19: a card never reaches this platform, whatever the name or the shape of the field. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"number\":\"" + CARD_NUMBER + "\"",
        "\"card\":{\"number\":\"" + CARD_NUMBER + "\",\"securityCode\":\"123\"}",
        "\"cards\":[\"" + CARD_NUMBER + "\"]",
        "\"" + CARD_NUMBER + "\":true",
        "\"holder\":null",
        "\"tenantId\":\"" + CARD_NUMBER + "\"",
        "\"Amount\":\"" + CARD_NUMBER + "\""
      })
  void anyOtherFieldIsRefusedAndNotKept(String field) {
    CreatePaymentRequest request = read("{\"plan\":\"PRO\",\"method\":\"PIX\"," + field + "}");

    assertThatThrownBy(request::requireOnlyKnownFields)
        .isInstanceOf(UnexpectedPaymentFieldException.class)
        .hasNoCause()
        .message()
        .doesNotContain(CARD_NUMBER);
    assertThat(request)
        .usingRecursiveComparison()
        .ignoringFields("unexpectedField")
        .isEqualTo(new CreatePaymentRequest("PRO", "PIX"));
  }

  /** The exact names; and the value that was refused is not repeated. */
  @ParameterizedTest
  @ValueSource(strings = {"pro", "FREE", "", " PRO", CARD_NUMBER})
  void anotherPlanIsRefused(String plan) {
    assertThatThrownBy(() -> new CreatePaymentRequest(plan, "PIX").paidPlan())
        .isInstanceOf(InvalidPurchasePlanException.class)
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  @ParameterizedTest
  @ValueSource(strings = {"pix", "BOLETO", "", "PIX ", CARD_NUMBER})
  void anotherMethodIsRefused(String method) {
    assertThatThrownBy(() -> new CreatePaymentRequest("PRO", method).paymentMethod())
        .isInstanceOf(InvalidPaymentMethodException.class)
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  /** The code pays, so a line of log with the answer must not carry it. */
  @Test
  void theAnswerDoesNotShowItsCodeAsText() {
    PaymentResponse answer =
        new PaymentResponse(
            "id", "PRO", "PIX", "AWAITING_PAYMENT", 4990, "BRL", 30, "codigo", null, null, "agora");

    assertThat(answer.toString()).contains("AWAITING_PAYMENT").doesNotContain("codigo");
  }

  private static CreatePaymentRequest read(String body) {
    return JSON.readValue(body, CreatePaymentRequest.class);
  }
}
