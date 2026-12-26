package com.guilhermedosantoss.nexus.bootstrap.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.json.JsonWriter;

/**
 * What the log redaction removes, what it keeps, and that it is applied to every text value of a
 * structured entry (OBS-01). The samples are synthetic: none is a real credential.
 */
class SensitiveDataRedactorTest {

  // A token shaped like a JWT (three base64url segments, the first an encoded JSON header), built
  // at run time from harmless text, so no credential-shaped literal lives in the source (the secret
  // scanner of the pre-push gate refuses those, and rightly makes no exception for tests).
  private static final String JWT =
      base64Url("{\"alg\":\"none\"}")
          + "."
          + base64Url("{\"sub\":\"synthetic\"}")
          + "."
          + base64Url("synthetic-signature");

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
    // The shape of an invitation token (32 bytes, base64url without padding), from fixed bytes.
    String invitationToken = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);
    assertThat(invitationToken).hasSize(43);
    assertThat(SensitiveDataRedactor.redact("accept " + invitationToken + " failed"))
        .isEqualTo("accept [REDACTED] failed");
  }

  /** Card numbers pass the Luhn check; ordinary long numbers (timestamps, counters) do not. */
  @Test
  void removesCardNumbersButNotOrdinaryLongNumbers() {
    assertThat(SensitiveDataRedactor.redact("card 4111 1111 1111 1111 refused"))
        .isEqualTo("card [REDACTED] refused");
    assertThat(SensitiveDataRedactor.redact("card 4111111111111111")).isEqualTo("card [REDACTED]");
    assertThat(SensitiveDataRedactor.redact("took 1234567890123 ns")).contains("1234567890123");
  }

  @Test
  void masksEmailAddressesKeepingTheDomain() {
    assertThat(SensitiveDataRedactor.redact("invited joana.silva@example.com"))
        .isEqualTo("invited j***@example.com");
  }

  /** What an investigation needs stays: identifiers, routes, codes, durations. */
  @Test
  void keepsIdentifiersRoutesAndCodes() {
    String line =
        "HTTP problem status=403 code=auth.access_denied method=GET"
            + " route=/app/api/v1/organizations/{tenantId} tenant=6f1c2b3a-0d4e-4f5a-8b6c-7d8e9f0a1b2c"
            + " correlationId=0f8fad5b-d9cb-469f-a165-70867728950e";

    assertThat(SensitiveDataRedactor.redact(line)).isEqualTo(line);
    assertThat(SensitiveDataRedactor.redact(null)).isNull();
    assertThat(SensitiveDataRedactor.redact("")).isEmpty();
  }

  /** The customizer applies the redactor to every text value of the entry, nested ones included. */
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
