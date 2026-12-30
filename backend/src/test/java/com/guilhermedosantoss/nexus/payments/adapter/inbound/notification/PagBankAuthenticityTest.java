package com.guilhermedosantoss.nexus.payments.adapter.inbound.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.payments.adapter.inbound.notification.PagBankAuthenticity.Mechanism;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * O que prova que uma mensagem vem do PagBank (PAY-05), nos dois mecanismos como o provedor os
 * documenta, e que só o escolhido vale. As chaves são geradas pelo teste, e nenhuma credencial de
 * conta real participa. Que o provedor envia mesmo um deles só se prova no sandbox.
 */
class PagBankAuthenticityTest {

  private static final byte[] BODY =
      "{\"id\":\"ORDE_1\",\"nome\":\"José\"}".getBytes(StandardCharsets.UTF_8);

  /** SHA-256 de {@code synthetic-account-} e do corpo, calculado com {@code sha256sum}. */
  private static final String DIGEST =
      "b3d78fe86f10a6b55fcc4239925e7ebc7925e14b5bc7af56ad8cf6716c4cc267";

  private static final String ACCOUNT = "synthetic-account";

  private static final PagBankSender PROVIDER = new PagBankSender();
  private static final PagBankSender ANOTHER = new PagBankSender();

  private final PagBankAuthenticity bySignature = signedBy(PROVIDER.publishedKey());
  private final PagBankAuthenticity byDigest = digestedWith(ACCOUNT);

  // -------------------------------------------------------------------------------- a assinatura

  @Test
  void aBodySignedByTheProviderIsProven() {
    assertThat(bySignature.proves(List.of(PROVIDER.sign(BODY)), List.of(), BODY)).isTrue();
  }

  /** Um byte a mais, um a menos ou um diferente, mesmo que o JSON diga a mesma coisa. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"id\":\"ORDE_1\",\"nome\":\"José\"} ",
        "{\"id\":\"ORDE_1\", \"nome\":\"José\"}",
        "{\"id\":\"ORDE_2\",\"nome\":\"José\"}",
        ""
      })
  void theSignatureOfOneBodyDoesNotProveAnother(String another) {
    byte[] received = another.getBytes(StandardCharsets.UTF_8);

    assertThat(bySignature.proves(List.of(PROVIDER.sign(BODY)), List.of(), received)).isFalse();
  }

  @Test
  void theSignatureOfAnybodyElseProvesNothing() {
    assertThat(bySignature.proves(List.of(ANOTHER.sign(BODY)), List.of(), BODY)).isFalse();
  }

  /** Enquanto troca a chave, o provedor envia duas, em qualquer das formas que documenta. */
  @Test
  void oneValidSignatureAmongSeveralIsEnough() {
    String valid = PROVIDER.sign(BODY);
    String old = ANOTHER.sign(BODY);

    for (List<String> headers :
        List.of(
            List.of(old, valid),
            List.of(old + "," + valid),
            List.of(old + ", " + valid),
            List.of("[\t" + old + ", " + valid + " ]"),
            List.of("not base64 !", "", ",", valid),
            List.of("AAAA", valid))) {
      assertThat(bySignature.proves(headers, List.of(), BODY)).as(headers.toString()).isTrue();
    }
  }

  /** Cada uma custa uma operação de chave pública, gasta por conta de quem envia. */
  @Test
  void onlyTheFirstSignaturesAreChecked() {
    String valid = PROVIDER.sign(BODY);

    assertThat(bySignature.proves(List.of("AAAA,AAAA,AAAA," + valid), List.of(), BODY)).isTrue();
    assertThat(bySignature.proves(List.of("AAAA,AAAA,AAAA,AAAA," + valid), List.of(), BODY))
        .isFalse();
  }

  /** A chave foi trocada, e as duas ficam configuradas até a antiga sair de uso. */
  @Test
  void anyOfTheConfiguredKeysProves() {
    PagBankAuthenticity both =
        signedBy(ANOTHER.publishedKey(), " " + PROVIDER.publishedKey() + "\n");

    assertThat(both.proves(List.of(PROVIDER.sign(BODY)), List.of(), BODY)).isTrue();
    assertThat(both.proves(List.of(ANOTHER.sign(BODY)), List.of(), BODY)).isTrue();
    assertThat(both.proves(List.of(new PagBankSender().sign(BODY)), List.of(), BODY)).isFalse();
  }

  /** O exemplo da documentação do provedor: o que ele publica é o que se lê aqui. */
  @Test
  void theFormInWhichTheProviderPublishesItsKeyIsRead() {
    String example =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEMgZPv1MegPbRkddk7LdfRtix4uTVs5HeAE0kjlzEJwod3aSI"
            + "cG3LiKbQFOxHzYlzqrq8xXO/T+VbstgwuHPjzg==";

    assertThat(signedBy(example).proves(List.of(), List.of(), BODY)).isFalse();
  }

  /** Melhor não subir do que recusar toda notificação e descobrir semanas depois. */
  @Test
  void aKeyThatCannotBeReadStopsTheApplication() throws GeneralSecurityException {
    KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
    rsa.initialize(2048);
    for (String unreadable :
        List.of(
            "",
            "not base64 !",
            "AAAA",
            Base64.getEncoder().encodeToString(rsa.generateKeyPair().getPublic().getEncoded()))) {
      assertThatThrownBy(() -> signedBy(unreadable))
          .as(unreadable)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("webhook public key");
    }
  }

  // ------------------------------------------------------------------------------------- o resumo

  /** O valor esperado não é calculado pelo código sob teste. */
  @Test
  void theDigestOfTheAccountAndOfTheBodyIsProven() {
    assertThat(byDigest.proves(List.of(), List.of(DIGEST), BODY)).isTrue();
    assertThat(byDigest.proves(List.of(), List.of("another", DIGEST), BODY)).isTrue();
  }

  @Test
  void anyOtherDigestProvesNothing() {
    byte[] altered = BODY.clone();
    altered[8]++;

    assertThat(byDigest.proves(List.of(), List.of(DIGEST), altered)).isFalse();
    for (String another :
        List.of(DIGEST.toUpperCase(Locale.ROOT), DIGEST.substring(1), "", " " + DIGEST)) {
      assertThat(byDigest.proves(List.of(), List.of(another), BODY)).as(another).isFalse();
    }
    assertThat(digestedWith("another").proves(List.of(), List.of(DIGEST), BODY)).isFalse();
  }

  // ---------------------------------------------------------------------- o mecanismo em vigor

  /**
   * As duas credenciais existem, e só o mecanismo escolhido prova. Se um valesse pelo outro, quem
   * decide seria o mais fraco, e guardar o token para chamar o provedor já o ligaria.
   */
  @Test
  void onlyTheChosenMechanismCountsEvenWithBothCredentials() {
    List<String> keys = List.of(PROVIDER.publishedKey());
    List<String> signature = List.of(PROVIDER.sign(BODY));
    List<String> digest = List.of(DIGEST);

    PagBankAuthenticity digestInForce =
        PagBankAuthenticity.of(Mechanism.X_AUTHENTICITY_TOKEN, keys, ACCOUNT);
    assertThat(digestInForce.proves(List.of(), digest, BODY)).isTrue();
    assertThat(digestInForce.proves(signature, List.of(), BODY)).isFalse();
    assertThat(digestInForce.proves(signature, List.of("another"), BODY)).isFalse();

    PagBankAuthenticity signatureInForce =
        PagBankAuthenticity.of(Mechanism.X_PAYLOAD_SIGNATURE, keys, ACCOUNT);
    assertThat(signatureInForce.proves(signature, List.of(), BODY)).isTrue();
    assertThat(signatureInForce.proves(List.of(), digest, BODY)).isFalse();
    assertThat(signatureInForce.proves(List.of("AAAA"), digest, BODY)).isFalse();
  }

  /** O padrão. As credenciais podem estar lá, e nenhuma prova é aceita sem a escolha. */
  @Test
  void withoutAChosenMechanismNothingIsEverProven() {
    PagBankAuthenticity none =
        PagBankAuthenticity.of(Mechanism.NONE, List.of(PROVIDER.publishedKey()), ACCOUNT);

    assertThat(none.proves(List.of(PROVIDER.sign(BODY)), List.of(DIGEST), BODY)).isFalse();
    assertThat(none.proves(List.of(), List.of(), BODY)).isFalse();
  }

  /** Com o token em branco, qualquer um calcularia o resumo; sem chave, nada seria aceito. */
  @ParameterizedTest
  @ValueSource(strings = {"", " ", "\n"})
  void aMechanismWithoutItsCredentialStopsTheApplication(String blank) {
    List<String> keys = List.of(PROVIDER.publishedKey());

    assertThatThrownBy(() -> PagBankAuthenticity.of(Mechanism.X_AUTHENTICITY_TOKEN, keys, blank))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("x-authenticity-token need the token of the account");
    assertThatThrownBy(
            () -> PagBankAuthenticity.of(Mechanism.X_PAYLOAD_SIGNATURE, List.of(), ACCOUNT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("x-payload-signature need a webhook public key")
        .hasMessageNotContaining(ACCOUNT);
  }

  /** Um token copiado com uma quebra de linha no fim continua sendo o mesmo token. */
  @Test
  void theSpacesAroundTheTokenAreNotPartOfIt() {
    assertThat(digestedWith(" " + ACCOUNT + "\n").proves(List.of(), List.of(DIGEST), BODY))
        .isTrue();
  }

  private static PagBankAuthenticity signedBy(String... publishedKeys) {
    return PagBankAuthenticity.of(Mechanism.X_PAYLOAD_SIGNATURE, List.of(publishedKeys), "");
  }

  private static PagBankAuthenticity digestedWith(String accountToken) {
    return PagBankAuthenticity.of(Mechanism.X_AUTHENTICITY_TOKEN, List.of(), accountToken);
  }
}
