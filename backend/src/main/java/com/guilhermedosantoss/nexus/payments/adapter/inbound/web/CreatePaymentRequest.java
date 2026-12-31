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
 * Corpo de {@code POST .../payments} (PAY-03): {@code {"plan": "PRO", "method": "PIX"}}. O que
 * comprar e como pagar, e mais nada.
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

  /** O plano a comprar; quem chama já conferiu {@link #requireOnlyKnownFields()}. */
  PaidPlan paidPlan() {
    return constant(PaidPlan.values(), plan, InvalidPurchasePlanException::new);
  }

  PaymentMethod paymentMethod() {
    return constant(PaymentMethod.values(), method, InvalidPaymentMethodException::new);
  }

  /**
   * Antes de ler o plano e o meio, para uma requisição com dados de cartão ser respondida sobre
   * isso, e não sobre os valores deles. Uma requisição sem plano ou sem meio já foi recusada antes,
   * na validação do corpo, e os dados de cartão dela também não foram lidos.
   */
  void requireOnlyKnownFields() {
    if (unexpectedField) {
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
