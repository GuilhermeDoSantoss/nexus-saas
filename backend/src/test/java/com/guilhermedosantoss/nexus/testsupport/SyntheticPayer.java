package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.domain.payment.CardAuthentication;
import com.guilhermedosantoss.nexus.payments.domain.payment.EncryptedCard;
import com.guilhermedosantoss.nexus.payments.domain.payment.Payer;
import com.guilhermedosantoss.nexus.payments.domain.payment.PayerDocument;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/**
 * Quem paga nos testes. O número é o da documentação do provedor, com dígitos verificadores
 * corretos, e não é de ninguém que esta plataforma conheça. O cartão cifrado só tem a forma de um:
 * não há nada dentro dele.
 */
public final class SyntheticPayer {

  /** Como vai no corpo de uma requisição. */
  public static final String CPF = "12345678909";

  /** Do tamanho do que produz a chave de 2048 bits do provedor. */
  public static final String ENCRYPTED_CARD =
      Base64.getEncoder()
          .encodeToString(
              "cartao cifrado sintetico"
                  .repeat(11)
                  .substring(0, 256)
                  .getBytes(StandardCharsets.UTF_8));

  public static final String CARD_HOLDER = "Ana Sintética";

  public static final Payer PAYER = Payer.identifiedBy(new PayerDocument(CPF));

  public static final Payer WITH_CARD =
      new Payer(PAYER.document(), Optional.of(new EncryptedCard(ENCRYPTED_CARD, CARD_HOLDER)));

  /** Como a biblioteca do provedor o devolve à página ao fim do 3DS. */
  public static final String AUTHENTICATION = "3DS_0000000F-0000-4000-8000-00000000001F";

  /** Com a autenticação do portador, que o débito exige. */
  public static final Payer AUTHENTICATED =
      new Payer(
          PAYER.document(),
          WITH_CARD
              .card()
              .map(card -> card.authenticatedBy(new CardAuthentication(AUTHENTICATION))));

  private SyntheticPayer() {}

  /** O corpo que inicia a compra do PRO por um meio. */
  public static String purchase(String method) {
    return "{\"plan\":\"PRO\",\"method\":\"%s\",\"payerDocument\":\"%s\"}".formatted(method, CPF);
  }

  /** O mesmo, com o cartão cifrado que o provedor de verdade exige. */
  public static String purchaseWithCard(String method) {
    return """
    {"plan": "PRO", "method": "%s", "payerDocument": "%s",
     "card": {"encrypted": "%s", "holderName": "%s"}}
    """
        .formatted(method, CPF, ENCRYPTED_CARD, CARD_HOLDER);
  }

  /** O mesmo, com a autenticação do portador. */
  public static String purchaseWithAuthenticatedCard(String method) {
    return purchaseWithCard(method)
        .replace("}}", ", \"authenticationId\": \"" + AUTHENTICATION + "\"}}");
  }
}
