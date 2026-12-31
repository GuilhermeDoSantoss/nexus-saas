package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.json.JsonWriter;

/**
 * O que o mascaramento dos logs retira, o que ele mantém, e que ele vale para todo texto de uma
 * entrada estruturada (OBS-01). As amostras são sintéticas: nenhuma é credencial, documento ou
 * cobrança de verdade.
 */
class SensitiveDataRedactorTest {

  // Um token com a forma de um JWT (três partes em base64url, a primeira um cabeçalho JSON),
  // montado
  // na execução a partir de texto inofensivo. Assim nenhum literal com forma de credencial fica no
  // código: o scanner de segredos recusa, e com razão não abre exceção para testes.
  private static final String JWT =
      base64Url("{\"alg\":\"none\"}")
          + "."
          + base64Url("{\"sub\":\"synthetic\"}")
          + "."
          + base64Url("synthetic-signature");

  private static final int LONG = 400_000;

  // Pix copia e cola no formato público (BR Code), com chave, nome e cidade inventados. O segundo é
  // o de uma cobrança só, que traz o indicador de uso único depois da versão.
  private static final String PIX_CODE =
      "00020126580014br.gov.bcb.pix0136synthetic-key-that-is-nobody-s-at-all520400005303986"
          + "540549.905802BR5909SYNTHETIC6009SAO PAULO62070503***6304ABCD";
  private static final String PIX_CODE_OF_ONE_CHARGE =
      "00020101021226580014BR.COM.PAGBANK0136synthetic-key-that-is-nobody-s-at-all520400005303986"
          + "540549.905802BR5909SYNTHETIC6009SAO PAULO62070503***630412ef";

  @Test
  void removesBearerCredentialsAndTokensWithoutTheScheme() {
    assertThat(SensitiveDataRedactor.redact("Authorization: Bearer abc.DEF-123_xyz"))
        .doesNotContain("abc.DEF-123_xyz");
    assertThat(SensitiveDataRedactor.redact("refused token " + JWT + " at the edge"))
        .isEqualTo("refused token [REDACTED] at the edge");
  }

  @Test
  void removesTheValueOfKeysThatNameASecret() {
    String redacted =
        SensitiveDataRedactor.redact(
            "url=jdbc:postgresql://db/nexus password=s3cr3t client_secret: \"abc\" token=xyz");

    assertThat(redacted)
        .doesNotContain("s3cr3t")
        .doesNotContain("abc\"")
        .doesNotContain("xyz")
        .contains("password=[REDACTED]")
        .contains("url=jdbc:postgresql://db/nexus");
  }

  @Test
  void removesTheApplicationsCookiesAndInvitationTokens() {
    assertThat(SensitiveDataRedactor.redact("Cookie NEXUS_SESSION=AB12CD; XSRF-TOKEN=ef-34"))
        .doesNotContain("AB12CD")
        .doesNotContain("ef-34");
    // A forma de um token de convite (32 bytes em base64url, sem preenchimento), de bytes fixos.
    String invitationToken = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
    assertThat(invitationToken).hasSize(43);
    assertThat(SensitiveDataRedactor.redact("accept " + invitationToken + " failed"))
        .isEqualTo("accept [REDACTED] failed");
  }

  /**
   * Como um segredo aparece de verdade no meio de um texto: no corpo JSON que uma biblioteca cita,
   * no nome de uma variável de ambiente, no campo de um objeto impresso e no cabeçalho básico com
   * que a aplicação se identifica no Keycloak.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"access_token\":\"canary-value\",\"expires_in\":300}",
        "{\"token\" : \"canary-value with spaces canary-value\"}",
        "body \\\"client_secret\\\":\\\"canary-value\\\"",
        "{\"password\":\"start\\\"canary-value\"}",
        "NEXUS_PAGBANK_TOKEN=canary-value",
        "NEXUS_DB_PASSWORD: canary-value",
        "Settings[clientSecret=canary-value, retries=2]",
        "Authorization: Basic canary-value",
        "\"authorization\":\"Basic canary-value\"",
        "Cookie: AUTH_SESSION_ID=canary-value; KEYCLOAK_IDENTITY=canary-value",
        "Set-Cookie: theme=\"dark\"; KEYCLOAK_IDENTITY=canary-value",
        "{\"cookie\":\"theme=\\\"dark\\\"; KEYCLOAK_IDENTITY=canary-value\"}",
      })
  void removesASecretInEveryFormItIsWritten(String text) {
    assertThat(SensitiveDataRedactor.redact(text))
        .doesNotContain("canary-value")
        .contains("[REDACTED]");
  }

  /** O resto da linha é o que serve a quem investiga, e continua legível. */
  @Test
  void keepsWhatSurroundsASecret() {
    assertThat(
            SensitiveDataRedactor.redact("{\"access_token\":\"canary-value\",\"expires_in\":300}"))
        .isEqualTo("{\"access_token\":\"[REDACTED]\",\"expires_in\":300}");
    assertThat(SensitiveDataRedactor.redact("Settings[clientSecret=canary-value, retries=2]"))
        .isEqualTo("Settings[clientSecret=[REDACTED], retries=2]");
  }

  /** O que o provedor de pagamento recebe do cartão nunca passa por aqui, e não fica se passar. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"security_code\":\"987\"}",
        "securityCode=987",
        "cvv: 987",
        "{\"card\":{\"encrypted\":\"987\"}}",
      })
  void removesTheSecurityCodeAndTheEncryptedCard(String text) {
    assertThat(SensitiveDataRedactor.redact(text)).doesNotContain("987").contains("[REDACTED]");
  }

  /** Com pontuação, a forma já diz o que é. Só com dígitos, valem os dígitos verificadores. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "payer 123.456.789-09 refused",
        "payer 12345678909 refused",
        "payer 11.222.333/0001-81 refused",
        "payer 11222333000181 refused",
        "payer 12.ABC.345/01DE-35 refused",
      })
  void removesTheDocumentOfAPerson(String text) {
    assertThat(SensitiveDataRedactor.redact(text)).isEqualTo("payer [REDACTED] refused");
  }

  /** O nome do campo basta: um documento digitado errado continua sendo de alguém. */
  @Test
  void removesTheValueOfADocumentFieldWhateverItsFormat() {
    assertThat(SensitiveDataRedactor.redact("{\"tax_id\":\"123\"} cpf=456 taxId: 789"))
        .isEqualTo("{\"tax_id\":\"[REDACTED]\"} cpf=[REDACTED] taxId: [REDACTED]");
  }

  /** Quem lê um código destes consegue pagar a cobrança: ele não é só um identificador. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        PIX_CODE,
        PIX_CODE_OF_ONE_CHARGE,
        "00190.00009 01234.567890 12345.678901 1 23450000004990",
        "00190000090123456789012345678901123450000004990",
        "00191234500000049900000001234567890123456789",
        "836200000005 667800481000 180975657313 001589636081",
      })
  void removesWhatCanBeUsedToPay(String code) {
    assertThat(SensitiveDataRedactor.redact("charge " + code + " refused"))
        .isEqualTo("charge [REDACTED] refused");
  }

  /** Um texto cortado no meio perde a soma de verificação do fim, e o começo já basta. */
  @Test
  void removesAPixCodeThatWasCut() {
    assertThat(SensitiveDataRedactor.redact("charge " + PIX_CODE.substring(0, 60)))
        .isEqualTo("charge [REDACTED]");
  }

  /** O cartão passa na conta de Luhn; um número comprido qualquer (instante, contador), não. */
  @Test
  void removesCardNumbersButNotOrdinaryLongNumbers() {
    assertThat(SensitiveDataRedactor.redact("card 4111 1111 1111 1111 refused"))
        .isEqualTo("card [REDACTED] refused");
    assertThat(SensitiveDataRedactor.redact("card 4111111111111111")).isEqualTo("card [REDACTED]");
    assertThat(SensitiveDataRedactor.redact("took 1234567890123 ns")).contains("1234567890123");
    assertThat(SensitiveDataRedactor.redact("took 12345678901 ns")).contains("12345678901");
  }

  @Test
  void masksEmailAddressesKeepingTheDomain() {
    assertThat(SensitiveDataRedactor.redact("invited joana.silva@example.com"))
        .isEqualTo("invited j***@example.com");
    assertThat(SensitiveDataRedactor.redact("to <a@mail.example.com>, ana.b+c@example.com."))
        .isEqualTo("to <a***@mail.example.com>, a***@example.com.");
    assertThat(SensitiveDataRedactor.redact("user@localhost")).isEqualTo("user@localhost");
  }

  /**
   * Um texto longo e hostil é mascarado em milissegundos. O limite de tempo é folgado de propósito:
   * um padrão que volte a crescer com o quadrado do tamanho leva minutos aqui, e não segundos.
   */
  @ParameterizedTest
  @MethodSource("hostileTexts")
  void neverHoldsTheThreadThatIsLogging(String text) {
    assertTimeoutPreemptively(
        Duration.ofSeconds(20), () -> assertThat(SensitiveDataRedactor.redact(text)).isNotEmpty());
  }

  // Cada repetição provoca um dos padrões a procurar um fim que não existe.
  private static Stream<Named<String>> hostileTexts() {
    return Stream.of(
        Named.of("a word without an at sign", "a".repeat(LONG)),
        Named.of("a domain of many labels", "a@" + "b.".repeat(LONG / 2)),
        Named.of("many at signs", "a@".repeat(LONG / 2)),
        Named.of("digits only", "1".repeat(LONG)),
        Named.of("digits and spaces", "1 ".repeat(LONG / 2)),
        Named.of("names of keys", "token".repeat(LONG / 5)),
        Named.of("a key and spaces", "token" + " ".repeat(LONG)),
        Named.of("a value that never ends", "\"password\":\"" + "x".repeat(LONG)),
        Named.of("a value of escaped quotes", "\"password\":\"" + "\\\"".repeat(LONG / 2)),
        Named.of("starts of a token", "eyJabcd.".repeat(LONG / 8)),
        Named.of("starts of a pix code", "00020126580014 ".repeat(LONG / 15)),
        Named.of("cookie headers", "cookie: ".repeat(LONG / 8)));
  }

  /** O que uma investigação precisa fica: identificadores, rotas, códigos e durações. */
  @Test
  void keepsIdentifiersRoutesAndCodes() {
    String line =
        "HTTP problem status=403 code=auth.access_denied method=GET"
            + " route=/app/api/v1/organizations/{tenantId} tenant=6f1c2b3a-0d4e-4f5a-8b6c-7d8e9f0a1b2c"
            + " correlationId=0f8fad5b-d9cb-469f-a165-70867728950e"
            + " at=2026-12-31T02:49:34.123456789Z took=0.12345678909 amount_cents=4990";

    assertThat(SensitiveDataRedactor.redact(line)).isEqualTo(line);
    assertThat(SensitiveDataRedactor.redact(null)).isNull();
    assertThat(SensitiveDataRedactor.redact("")).isEmpty();
  }

  /** O componente que escreve o log aplica o mascaramento a todo texto, inclusive o aninhado. */
  @Test
  void theCustomizerRedactsEveryTextValueOfAStructuredEntry() {
    Map<String, Object> entry = new LinkedHashMap<>();
    entry.put("message", "login failed for joana@example.com");
    entry.put("error", Map.of("message", "upstream said Bearer " + JWT));
    entry.put("correlationId", "0f8fad5b-d9cb-469f-a165-70867728950e");

    JsonWriter<Map<String, Object>> writer =
        JsonWriter.of(members -> {
          members.add("message", value -> value.get("message"));
          members.add("error", value -> value.get("error"));
          members.add("correlationId", value -> value.get("correlationId"));
          @SuppressWarnings({"unchecked", "rawtypes"})
          JsonWriter.Members<Object> untyped = (JsonWriter.Members) members;
          new RedactingJsonMembersCustomizer().customize(untyped);
        });

    String json = writer.writeToString(entry);

    assertThat(json)
        .contains("j***@example.com")
        .contains("Bearer [REDACTED]")
        .contains("0f8fad5b-d9cb-469f-a165-70867728950e")
        .doesNotContain("joana@")
        .doesNotContain(JWT);
  }

  private static String base64Url(String text) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(text.getBytes(StandardCharsets.UTF_8));
  }
}
