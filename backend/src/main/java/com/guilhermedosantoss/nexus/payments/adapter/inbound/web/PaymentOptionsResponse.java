package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentEnvironment;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOption;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentOptions;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Como se pode comprar agora ({@code PAY-08}, {@code WEB-09}).
 *
 * @param environment o que acontece com o dinheiro; {@code null} onde não há compra disponível
 * @param methods os meios, na ordem em que o produto os apresenta; vazio onde não há compra
 */
public record PaymentOptionsResponse(
    @Schema(
            description =
                "`SIMULATED`: o provedor do laboratório responde sozinho, e nada do que ele devolve"
                    + " pode ser pago. `SANDBOX`: o ambiente de testes do provedor. Em nenhum dos"
                    + " dois há dinheiro de verdade. Nulo onde não há contratação")
        String environment,
    List<PaymentOptionResponse> methods) {

  static PaymentOptionsResponse of(PaymentOptions options) {
    return new PaymentOptionsResponse(
        options.environment().map(PaymentEnvironment::name).orElse(null),
        options.methods().stream().map(PaymentOptionResponse::of).toList());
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
