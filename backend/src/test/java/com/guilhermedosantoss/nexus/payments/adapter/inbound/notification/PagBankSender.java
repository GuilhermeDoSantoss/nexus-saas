package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/**
 * PagBank as a sender of notifications, as its documentation describes it: the message of an order,
 * signed with a key that exists only while the test runs.
 */
final class PagBankSender {

  /** What the message says about who paid. Synthetic, and never to be found anywhere afterwards. */
  static final String PAYER_NAME = "Pessoa Sintética";

  static final String PAYER_EMAIL = "pagadora@example.com";
  static final String PAYER_DOCUMENT = "00000000191";

  private final KeyPair keys;

  PagBankSender() {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
      generator.initialize(new ECGenParameterSpec("secp256r1"));
      keys = generator.generateKeyPair();
    } catch (GeneralSecurityException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** The public key in the form in which the provider publishes it. */
  String publishedKey() {
    return Base64.getEncoder().encodeToString(keys.getPublic().getEncoded());
  }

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
   * The message of a paid order, with the fields of the official example that matter to whoever
   * reads it: ours at the top, the ones of the charge below with the same names, and the payer.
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
