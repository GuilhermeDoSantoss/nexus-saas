package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * O cartão de uma compra, já cifrado pela página ({@code PAY-08}).
 *
 * <p>Recusa o que não conhece pelo mesmo motivo que o corpo em que vem ({@link
 * CreatePaymentRequest}): aqui, um campo a mais seria quase certamente o número, a validade ou o
 * código de segurança. Um campo que falta é dito como cartão inválido, e não na validação geral do
 * corpo, para que um cartão em claro seja respondido como o que é.
 */
@Schema(
    description =
        "O cartão cifrado no navegador pela biblioteca do provedor, com a chave de"
            + " `payment-options`. Aceito só nos meios que usam cartão, e exigido quando a opção"
            + " traz a chave. O número, a validade e o código de segurança nunca são aceitos em"
            + " claro. É repassado ao provedor e não é guardado")
public final class EncryptedCardRequest {

  @Size(max = EncryptedCard.LONGEST_VALUE)
  private final String encrypted;

  @Size(max = EncryptedCard.LONGEST_HOLDER)
  private final String holderName;

  private boolean unexpectedField;

  @JsonCreator
  public EncryptedCardRequest(
      @JsonProperty("encrypted") String encrypted, @JsonProperty("holderName") String holderName) {
    this.encrypted = encrypted;
    this.holderName = holderName;
  }

  @JsonAnySetter
  void unknownField(String ignoredName, Object ignoredValue) {
    unexpectedField = true;
  }

  @Schema(
      description = "O texto que a biblioteca do provedor devolve; vale uma vez, por 48 horas",
      requiredMode = Schema.RequiredMode.REQUIRED)
  public String getEncrypted() {
    return encrypted;
  }

  @Schema(
      description = "O nome impresso no cartão, sem números",
      example = "Ana Exemplo",
      requiredMode = Schema.RequiredMode.REQUIRED)
  public String getHolderName() {
    return holderName;
  }

  boolean hasUnexpectedField() {
    return unexpectedField;
  }

  EncryptedCard card() {
    if (encrypted == null || holderName == null) {
      throw new InvalidCardException();
    }
    return EncryptedCard.parse(encrypted, holderName).orElseThrow(InvalidCardException::new);
  }
}
