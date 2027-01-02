package com.guilhermedosantoss.nexus.testsupport;

import com.guilhermedosantoss.nexus.payments.application.dto.CardPublicKey;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/**
 * Uma chave pública de cartão gerada para os testes. A metade privada é descartada: nada do que for
 * cifrado com ela pode ser aberto.
 */
public final class SyntheticCardKey {

  public static final CardPublicKey KEY = new CardPublicKey(ofBits("RSA", 2048));

  private SyntheticCardKey() {}

  /** Uma chave pública como o provedor a escreveria, boa ou não para cifrar um cartão. */
  public static String ofBits(String algorithm, int bits) {
    try {
      KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
      generator.initialize(bits);
      return Base64.getEncoder()
          .encodeToString(generator.generateKeyPair().getPublic().getEncoded());
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
