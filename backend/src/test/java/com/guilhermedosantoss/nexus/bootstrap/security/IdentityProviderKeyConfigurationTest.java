package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.util.unit.DataSize;

/**
 * Startup rules of the replaced JWT decoder.
 *
 * <p>Spring Boot's own decoder silently skips the issuer or audience check when the property is
 * empty. The replacement must not inherit that: a token API without those checks accepts tokens
 * issued to any other client of the same provider. Building the decoder must also not contact the
 * provider, so an unavailable provider never blocks startup.
 */
class IdentityProviderKeyConfigurationTest {

  /** Nothing listens here: building the decoder must not try to connect. */
  private static final String UNREACHABLE = "http://127.0.0.1:9/realms/nexus/certs";

  private static final IdentityProviderKeySettings SETTINGS =
      new IdentityProviderKeySettings(
          Duration.ofSeconds(2),
          Duration.ofSeconds(3),
          DataSize.ofKilobytes(50),
          Duration.ofMinutes(5),
          Duration.ofSeconds(30),
          Duration.ofHours(1));

  private final IdentityProviderKeyConfiguration configuration =
      new IdentityProviderKeyConfiguration();

  @Test
  void aCompleteConfigurationBuildsTheDecoderWithoutContactingTheProvider() {
    assertThat(
            configuration.jwtDecoder(
                properties("https://issuer.test", List.of("nexus-api")), SETTINGS))
        .isNotNull();
  }

  @Test
  void anEmptyAudienceListRefusesToStart() {
    assertThatIllegalStateException()
        .isThrownBy(
            () -> configuration.jwtDecoder(properties("https://issuer.test", List.of()), SETTINGS))
        .withMessageContaining("audiences");
  }

  @Test
  void aMissingIssuerRefusesToStart() {
    assertThatIllegalStateException()
        .isThrownBy(() -> configuration.jwtDecoder(properties(" ", List.of("nexus-api")), SETTINGS))
        .withMessageContaining("issuer-uri");
  }

  private static OAuth2ResourceServerProperties properties(String issuer, List<String> audiences) {
    OAuth2ResourceServerProperties properties = new OAuth2ResourceServerProperties();
    properties.getJwt().setIssuerUri(issuer);
    properties.getJwt().setJwkSetUri(UNREACHABLE);
    properties.getJwt().setAudiences(audiences);
    return properties;
  }
}
