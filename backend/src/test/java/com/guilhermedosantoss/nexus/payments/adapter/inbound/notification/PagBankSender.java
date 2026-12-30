package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * O PagBank como remetente de notificações, como a documentação dele descreve: a mensagem de um
 * pedido e as duas provas de origem, com uma chave e um token que só existem enquanto o teste roda.
 */
final class PagBankSender {

  /**
   * O que a mensagem diz de quem pagou. Sintético, e não pode ser achado em lugar nenhum depois.
   */
  static final String PAYER_NAME = "Pessoa Sintética";

  static final String PAYER_EMAIL = "pagadora@example.com";
  static final String PAYER_DOCUMENT = "00000000191";

  private final KeyPair keys;
  private final String accountToken = "synthetic-account-" + UUID.randomUUID();

  PagBankSender() {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      keys = generator.generateKeyPair();
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** A chave pública na forma em que o provedor a publica. */
  String publishedKey() {
    return Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
  }

  String accountToken() {
    return accountToken;
  }

  /** O valor de {@code x-authenticity-token}: token da conta, hífen e corpo, em SHA-256. */
  String digest(byte[] body) {
    try {
      MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
      sha256.update((accountToken + "-").getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(sha256.digest(body));
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** O valor de {@code x-payload-signature}. */
  String sign(byte[] body) {
    try {
      Signature signer = Signature.getInstance("SHA256withECDSA");
      signer.initSign(keys.getPrivate());
      signer.update(body);
      return Base64.getEncoder().encodeToString(signer.sign());
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /**
   * A mensagem de um pedido pago, com os campos do exemplo oficial que importam a quem lê: os
   * nossos no topo, os da cobrança abaixo com os mesmos nomes, e quem pagou.
   */
  static byte[] orderPaid(String order, String reference) {
    return """
    {
      "id": "%s",
      "reference_id": "%s",
      "created_at": "2026-12-30T10:00:00.000-03:00",
      "customer": {"name": "%s", "email": "%s", "tax_id": "%s"},
      "items": [{"reference_id": "PRO", "name": "Nexus SaaS PRO", "quantity": 1}],
      "charges": [
        {
          "id": "CHAR_F1F10115-09F4-4560-85F5-A828D9F96300",
          "reference_id": "another-reference",
          "status": "PAID",
          "amount": {"value": 1, "currency": "BRL"}
        }
      ]
    }
    """
        .formatted(order, reference, PAYER_NAME, PAYER_EMAIL, PAYER_DOCUMENT)
        .getBytes(StandardCharsets.UTF_8);
  }
}
