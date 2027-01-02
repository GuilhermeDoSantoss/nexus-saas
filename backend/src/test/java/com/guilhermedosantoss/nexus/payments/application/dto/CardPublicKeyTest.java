package com.guilhermedosantoss.nexus.payments.application.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.testsupport.SyntheticCardKey;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A chave que vai para a página (PAY-08): só uma que o navegador consiga usar para proteger algo.
 */
class CardPublicKeyTest {

  @Test
  void aStrongRsaKeyIsAccepted() {
    String written = SyntheticCardKey.ofBits("RSA", 2048);

    assertThat(new CardPublicKey(written).value()).isEqualTo(written);
  }

  @Test
  void whatCannotProtectACardIsRefused() {
    String strong = SyntheticCardKey.KEY.value();
    for (String value :
        List.of(
            "",
            "chave",
            strong.substring(0, strong.length() / 2),
            "-----BEGIN PUBLIC KEY-----\n" + strong + "\n-----END PUBLIC KEY-----",
            SyntheticCardKey.ofBits("RSA", 1024),
            SyntheticCardKey.ofBits("EC", 256))) {
      assertThatThrownBy(() -> new CardPublicKey(value))
          .as(value)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Not a public key that can protect a card");
    }
  }
}
