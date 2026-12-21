package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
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
    assertThat(decoder(properties("https://issuer.test", List.of("nexus-api")))).isNotNull();
  }

  @Test
  void anEmptyAudienceListRefusesToStart() {
    assertThatIllegalStateException()
        .isThrownBy(() -> decoder(properties("https://issuer.test", List.of())))
        .withMessageContaining("audiences");
  }

  @Test
  void aMissingIssuerRefusesToStart() {
    assertThatIllegalStateException()
        .isThrownBy(() -> decoder(properties(" ", List.of("nexus-api"))))
        .withMessageContaining("issuer-uri");
  }

  /**
   * The ID token decoder factory shares the key source and builds its decoder lazily, so it can be
   * created without the provider too; the decoder is the same instance for every login.
   */
  @Test
  void theIdTokenDecoderIsBuiltOncePerRegistrationWithoutContactingTheProvider() {
    OAuth2ResourceServerProperties properties =
        properties("https://issuer.test", List.of("nexus-api"));
    var factory =
        configuration.idTokenDecoderFactory(
            properties, configuration.identityProviderKeys(properties, SETTINGS));
    ClientRegistration registration =
        ClientRegistration.withRegistrationId("keycloak")
            .clientId("nexus-bff")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("https://app.test/login/oauth2/code/keycloak")
            .authorizationUri("https://issuer.test/auth")
            .tokenUri("https://issuer.test/token")
            .issuerUri("https://issuer.test")
            .build();

    assertThat(factory.createDecoder(registration)).isSameAs(factory.createDecoder(registration));
  }

  private JwtDecoder decoder(OAuth2ResourceServerProperties properties) {
    return configuration.jwtDecoder(
        properties, configuration.identityProviderKeys(properties, SETTINGS));
  }

  private static OAuth2ResourceServerProperties properties(String issuer, List<String> audiences) {
    OAuth2ResourceServerProperties properties = new OAuth2ResourceServerProperties();
    properties.getJwt().setIssuerUri(issuer);
    properties.getJwt().setJwkSetUri(UNREACHABLE);
    properties.getJwt().setAudiences(audiences);
    return properties;
  }
}
