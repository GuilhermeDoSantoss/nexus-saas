package com.guilhermedosantoss.nexus.payments.application.dto;

import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

/**
 * A chave com que a página cifra um cartão antes de ele sair do navegador ({@code PAY-08}).
 *
 * <p>É pública e vai para a página. Ela é conferida antes disso porque quem cifraria com uma chave
 * estragada é o navegador do cliente: ele descobriria o problema só depois de digitar o cartão.
 *
 * @param value a chave RSA no formato X.509, em base64, sem cabeçalho
 */
public record CardPublicKey(String value) {

  /** Abaixo disso a cifra não protege um cartão. */
  private static final int SMALLEST_KEY_BITS = 2048;

  /**
   * @throws IllegalArgumentException se não é uma chave RSA com pelo menos 2048 bits
   */
  public CardPublicKey {
    Objects.requireNonNull(value, "value");
    if (!isStrongRsaKey(value)) {
      throw new IllegalArgumentException("Not a public key that can protect a card");
    }
  }

  private static boolean isStrongRsaKey(String value) {
    try {
      byte[] encoded = Base64.getDecoder().decode(value);
      return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded))
              instanceof RSAPublicKey key
          && key.getModulus().bitLength() >= SMALLEST_KEY_BITS;
    } catch (IllegalArgumentException | InvalidKeySpecException notOne) {
      return false;
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException("Every Java platform has RSA", impossible);
    }
  }
}
