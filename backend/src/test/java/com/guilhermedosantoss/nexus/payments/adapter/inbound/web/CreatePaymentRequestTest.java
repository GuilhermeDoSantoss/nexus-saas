package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.application.usecase.CardAuthenticationRequiredException;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * O corpo de uma compra como o Jackson o lê (PAY-03): o que é ignorado, o que é recusado, e que
 * nada enviado por engano fica no objeto.
 */
class CreatePaymentRequestTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String CARD_NUMBER = "4111111111111111";

  @ParameterizedTest
  @EnumSource(PaymentMethod.class)
  void thePlanAndTheMethodAreRead(PaymentMethod method) {
    CreatePaymentRequest request = read(SyntheticPayer.purchase(method.name()));

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThat(request.paidPlan()).isEqualTo(PaidPlan.PRO);
    assertThat(request.paymentMethod()).isEqualTo(method);
    assertThat(request.payer()).isEqualTo(SyntheticPayer.PAYER);
  }

  /** PAY-07: o que não é um CPF nem um CNPJ é recusado, e o que veio não é repetido. */
  @ParameterizedTest
  @ValueSource(strings = {"12345678900", "", "nao-e-um-documento", CARD_NUMBER})
  void whatIsNotTheDocumentOfAPayerIsRefused(String document) {
    assertThatThrownBy(() -> new CreatePaymentRequest("PRO", "PIX", document, null).payer())
        .isInstanceOf(InvalidPayerDocumentException.class)
        .hasMessage("The document of the payer is not a CPF or a CNPJ.");
  }

  /** PAY-08: o cartão cifrado chega a quem cobra, com o nome sem os espaços das pontas. */
  @ParameterizedTest
  @EnumSource(value = PaymentMethod.class, mode = EnumSource.Mode.EXCLUDE, names = "PIX")
  void aCardIsReadWithWhoPays(PaymentMethod method) {
    CreatePaymentRequest request =
        read(
            SyntheticPayer.purchaseWithCard(method.name())
                .replace(SyntheticPayer.CARD_HOLDER, " " + SyntheticPayer.CARD_HOLDER + " "));

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThat(request.payer()).isEqualTo(SyntheticPayer.WITH_CARD);
  }

  /** PAY-09: a autenticação vai junto com o cartão a que pertence. */
  @Test
  void theAuthenticationOfTheHolderIsReadWithTheCard() {
    CreatePaymentRequest request = read(SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD"));

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThat(request.payer()).isEqualTo(SyntheticPayer.AUTHENTICATED);
  }

  /** Cobrar sem usá-la deixaria quem comprou achando que o banco dele a garantiu. */
  @Test
  void anAuthenticationInAPurchaseByCreditIsRefused() {
    CreatePaymentRequest request =
        read(SyntheticPayer.purchaseWithAuthenticatedCard("CREDIT_CARD"));

    assertThatThrownBy(request::payer).isInstanceOf(UnexpectedPaymentFieldException.class);
  }

  /** O que não é o identificador de uma é o mesmo que nenhuma, e o que veio não é repetido. */
  @ParameterizedTest
  @ValueSource(strings = {"", CARD_NUMBER, "3DS_", "nao-e-uma-autenticacao"})
  void whatIsNotAnAuthenticationIsRefused(String text) {
    CreatePaymentRequest request =
        read(
            SyntheticPayer.purchaseWithAuthenticatedCard("DEBIT_CARD")
                .replace(SyntheticPayer.AUTHENTICATION, text));

    assertThatThrownBy(request::payer)
        .isInstanceOf(CardAuthenticationRequiredException.class)
        .hasNoCause()
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  /** Um campo nulo é o mesmo que nenhum: é como muita página escreve o que não preencheu. */
  @Test
  void aNullCardIsNoCard() {
    CreatePaymentRequest request =
        read(
            "{\"plan\":\"PRO\",\"method\":\"PIX\",\"payerDocument\":\"%s\",\"card\":null}"
                .formatted(SyntheticPayer.CPF));

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThat(request.payer()).isEqualTo(SyntheticPayer.PAYER);
  }

  /** O cartão não iria a lugar nenhum: aceitá-lo em silêncio esconderia o engano da página. */
  @Test
  void aCardInAPurchaseByPixIsRefused() {
    CreatePaymentRequest request = read(SyntheticPayer.purchaseWithCard("PIX"));

    assertThatThrownBy(request::payer).isInstanceOf(UnexpectedPaymentFieldException.class);
  }

  /** O que falta, o que não foi cifrado e o que não é um nome: a mesma resposta, sem o valor. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"encrypted\":\"@CARD\"}",
        "{\"holderName\":\"Ana\"}",
        "{\"encrypted\":null,\"holderName\":\"Ana\"}",
        "{\"encrypted\":\"" + CARD_NUMBER + "\",\"holderName\":\"Ana\"}",
        "{\"encrypted\":\"@CARD\",\"holderName\":\"" + CARD_NUMBER + "\"}",
        "{\"encrypted\":\"@CARD\",\"holderName\":\"\"}"
      })
  void whatIsNotAnEncryptedCardIsRefused(String card) {
    CreatePaymentRequest request =
        read(
            "{\"plan\":\"PRO\",\"method\":\"CREDIT_CARD\",\"payerDocument\":\"%s\",\"card\":%s}"
                .formatted(
                    SyntheticPayer.CPF, card.replace("@CARD", SyntheticPayer.ENCRYPTED_CARD)));

    assertThatCode(request::requireOnlyKnownFields).doesNotThrowAnyException();
    assertThatThrownBy(request::payer)
        .isInstanceOf(InvalidCardException.class)
        .hasNoCause()
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  /** FR-PAY-02: um preço na requisição não muda nada, e também não é um erro. */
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

  /**
   * GOV-19: um cartão em claro nunca chega a esta plataforma, qualquer que seja o nome ou a forma
   * do campo, nem ao lado do cartão cifrado.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "\"number\":\"" + CARD_NUMBER + "\"",
        "\"card\":{\"number\":\"" + CARD_NUMBER + "\",\"securityCode\":\"123\"}",
        "\"card\":{\"encrypted\":\"a\",\"holderName\":\"Ana\",\"securityCode\":\"123\"}",
        "\"card\":{\"" + CARD_NUMBER + "\":{}}",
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
        .ignoringFields("unexpectedField", "card")
        .isEqualTo(new CreatePaymentRequest("PRO", "PIX", null, null));
  }

  /** Os nomes exatos; e o valor recusado não é repetido. */
  @ParameterizedTest
  @ValueSource(strings = {"pro", "FREE", "", " PRO", CARD_NUMBER})
  void anotherPlanIsRefused(String plan) {
    assertThatThrownBy(
            () -> new CreatePaymentRequest(plan, "PIX", SyntheticPayer.CPF, null).paidPlan())
        .isInstanceOf(InvalidPurchasePlanException.class)
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  @ParameterizedTest
  @ValueSource(strings = {"pix", "BOLETO", "", "PIX ", CARD_NUMBER})
  void anotherMethodIsRefused(String method) {
    assertThatThrownBy(
            () -> new CreatePaymentRequest("PRO", method, SyntheticPayer.CPF, null).paymentMethod())
        .isInstanceOf(InvalidPaymentMethodException.class)
        .message()
        .doesNotContain(CARD_NUMBER);
  }

  /** O código paga, então uma linha de log com a resposta não pode levá-lo. */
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
