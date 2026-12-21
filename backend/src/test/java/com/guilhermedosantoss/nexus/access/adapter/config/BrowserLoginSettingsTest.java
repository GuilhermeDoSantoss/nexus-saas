package com.guilhermedosantoss.nexus.access.adapter.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** A wrong browser login configuration fails the deployment, not a login ({@code IAM-02}). */
class BrowserLoginSettingsTest {

  private static final URI ISSUER = URI.create("http://localhost:8081/realms/nexus");

  @Test
  void redirectUrisComeFromTheConfiguredBaseUrlWhateverItsTrailingSlash() {
    BrowserLoginSettings settings = settings("secret", URI.create("https://app.example/"));

    assertThat(settings.redirectUri("keycloak"))
        .isEqualTo("https://app.example/login/oauth2/code/keycloak");
    assertThat(settings.postLogoutRedirectUri()).isEqualTo("https://app.example/");
  }

  @Test
  void theClientSecretIsNeverPrinted() {
    assertThat(settings("s3cr3t-value", URI.create("https://app.example")).toString())
        .doesNotContain("s3cr3t-value")
        .contains("<redacted>");
  }

  @Test
  void aMissingSecretRefusesToStart() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(" ", URI.create("https://app.example")))
        .withMessageContaining("client-secret");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "ftp://app.example",
        "https://app.example?next=evil",
        "https://app.example#x",
        "/relative"
      })
  void aBaseUrlThatIsNotAPlainAbsoluteHttpUrlRefusesToStart(String baseUrl) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings("secret", URI.create(baseUrl)))
        .withMessageContaining("application-base-url");
  }

  @Test
  void timeoutsMustBePositiveAndBounded() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> withTimeout(Duration.ZERO))
        .withMessageContaining("connect-timeout");
    assertThatIllegalArgumentException()
        .isThrownBy(() -> withTimeout(Duration.ofMinutes(1)))
        .withMessageContaining("connect-timeout");
  }

  private static BrowserLoginSettings settings(String secret, URI baseUrl) {
    return new BrowserLoginSettings(
        "nexus-bff",
        secret,
        ISSUER,
        URI.create(ISSUER + "/protocol/openid-connect/auth"),
        URI.create("http://keycloak:8080/realms/nexus/protocol/openid-connect/token"),
        URI.create(ISSUER + "/protocol/openid-connect/logout"),
        baseUrl,
        Duration.ofSeconds(2),
        Duration.ofSeconds(5));
  }

  private static BrowserLoginSettings withTimeout(Duration connectTimeout) {
    return new BrowserLoginSettings(
        "nexus-bff",
        "secret",
        ISSUER,
        URI.create(ISSUER + "/protocol/openid-connect/auth"),
        URI.create("http://keycloak:8080/realms/nexus/protocol/openid-connect/token"),
        URI.create(ISSUER + "/protocol/openid-connect/logout"),
        URI.create("https://app.example"),
        connectTimeout,
        Duration.ofSeconds(5));
  }
}
