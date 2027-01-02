package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOption;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Os meios pelos quais se pode comprar agora, na ordem em que o produto os apresenta; vazio onde
 * não há compra disponível ({@code PAY-08}).
 */
public record PaymentOptionsResponse(List<PaymentOptionResponse> methods) {

  static PaymentOptionsResponse of(List<PaymentOption> options) {
    return new PaymentOptionsResponse(options.stream().map(PaymentOptionResponse::of).toList());
  }

  /**
   * Um meio.
   *
   * @param method o nome dele, como a compra o espera
   * @param cardPublicKey a chave com que a página cifra o cartão; {@code null} quando a compra por
   *     este meio não pede um
   */
  public record PaymentOptionResponse(
      String method,
      @Schema(
              description =
                  "Chave pública RSA (X.509, base64) com que a página cifra o cartão. Presente, a"
                      + " compra por este meio exige `card`; nula, ela não o pede")
          String cardPublicKey) {

    static PaymentOptionResponse of(PaymentOption option) {
      return new PaymentOptionResponse(
          option.method().name(), option.cardKey().map(CardPublicKey::value).orElse(null));
    }
  }
}
