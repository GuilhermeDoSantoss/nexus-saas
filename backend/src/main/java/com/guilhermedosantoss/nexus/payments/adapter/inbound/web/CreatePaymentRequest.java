package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.PayerDocument;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Corpo de {@code POST .../payments} (PAY-03): o que comprar, como pagar, o CPF ou CNPJ de quem
 * paga e, numa compra por cartão, o cartão já cifrado ({@link EncryptedCardRequest}). Mais nada.
 *
 * <p>O documento e o nome no cartão são os únicos dados pessoais que se pedem, porque o provedor
 * não cria a cobrança sem eles ({@code PAY-07}, {@code PAY-08}). Vão para o provedor e não são
 * gravados, nem registrados em log, nem devolvidos.
 *
 * <p><b>Por que este corpo, diferente dos outros, recusa o que não conhece.</b> Um campo ignorado
 * em silêncio não faz mal num projeto. Aqui ele poderia ser o número de um cartão, enviado por uma
 * página mal escrita ou adulterada, e ignorá-lo deixaria a página continuar enviando. A requisição
 * é recusada com {@code payment.unexpected_field}, e só o fato fica: nem o nome nem o valor são
 * gravados, registrados em log ou repetidos ({@code GOV-19}).
 *
 * <p><b>Menos o preço.</b> Os nomes em {@link #PRICE_FIELDS} são ignorados, porque a resposta já
 * diz quanto foi cobrado: o preço do catálogo, diga a requisição o que disser (FR-PAY-02).
 *
 * <p>É uma classe, e não um record, porque um record não tem lugar para um campo que não é
 * guardado.
 */
public final class CreatePaymentRequest {

  /** O que uma página poderia enviar sobre o preço. Só o catálogo o diz. */
  private static final Set<String> PRICE_FIELDS =
      Set.of("amount", "amountCents", "price", "currency", "periodDays");

  @NotNull
  @Size(max = 32)
  private final String plan;

  @NotNull
  @Size(max = 32)
  private final String method;

  @NotNull
  @Size(max = 32)
  private final String payerDocument;

  @Valid private final EncryptedCardRequest card;

  private boolean unexpectedField;

  @JsonCreator
  public CreatePaymentRequest(
      @JsonProperty("plan") String plan,
      @JsonProperty("method") String method,
      @JsonProperty("payerDocument") String payerDocument,
      @JsonProperty("card") EncryptedCardRequest card) {
    this.plan = plan;
    this.method = method;
    this.payerDocument = payerDocument;
    this.card = card;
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

  /** O exemplo é o que a Receita Federal publicou para o CNPJ com letras: não é de ninguém. */
  @Schema(
      description =
          "CPF ou CNPJ de quem paga, com ou sem pontuação. Exigido pelo provedor; é repassado a"
              + " ele e não é guardado",
      example = "12.ABC.345/01DE-35")
  public String getPayerDocument() {
    return payerDocument;
  }

  public EncryptedCardRequest getCard() {
    return card;
  }

  /** O plano a comprar; quem chama já conferiu {@link #requireOnlyKnownFields()}. */
  PaidPlan paidPlan() {
    return constant(PaidPlan.values(), plan, InvalidPurchasePlanException::new);
  }

  PaymentMethod paymentMethod() {
    return constant(PaymentMethod.values(), method, InvalidPaymentMethodException::new);
  }

  /** Quem paga. Um cartão numa compra por Pix é recusado: a página se enganou de meio. */
  Payer payer() {
    PayerDocument document =
        PayerDocument.parse(payerDocument).orElseThrow(InvalidPayerDocumentException::new);
    if (card == null) {
      return Payer.identifiedBy(document);
    }
    PaymentMethod chosen = paymentMethod();
    if (!chosen.usesCard()) {
      throw new UnexpectedPaymentFieldException();
    }
    return new Payer(document, Optional.of(card.cardFor(chosen)));
  }

  /**
   * Antes de ler o resto do corpo, para uma requisição com dados de cartão ser respondida sobre
   * isso, e não sobre os outros valores. Uma requisição sem um dos campos já foi recusada antes, na
   * validação do corpo, e os dados de cartão dela também não foram lidos.
   */
  void requireOnlyKnownFields() {
    if (unexpectedField || (card != null && card.hasUnexpectedField())) {
      throw new UnexpectedPaymentFieldException();
    }
  }

  // O nome exato. O valor recusado nunca é repetido.
  private static <E extends Enum<E>> E constant(
      E[] values, String name, Supplier<RuntimeException> otherwise) {
    return Arrays.stream(values)
        .filter(value -> value.name().equals(name))
        .findFirst()
        .orElseThrow(otherwise);
  }
}
