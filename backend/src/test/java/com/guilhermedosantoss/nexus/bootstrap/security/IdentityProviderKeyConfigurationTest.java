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
 * As regras de início do decodificador de JWT substituído.
 *
 * <p>O decodificador do próprio Spring Boot pula em silêncio a conferência de emissor ou de
 * audiência quando a propriedade está vazia. O substituto não pode herdar isso: uma API de tokens
 * sem essas conferências aceita tokens emitidos para qualquer outro cliente do mesmo provedor.
 * Montar o decodificador também não pode contatar o provedor, para um indisponível nunca impedir o
 * início.
 */
class IdentityProviderKeyConfigurationTest {

  /** Nada atende aqui: montar o decodificador não pode tentar se conectar. */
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
   * A fábrica do decodificador de ID token usa a mesma fonte de chaves e só monta o decodificador
   * quando precisa, então também pode ser criada sem o provedor; o decodificador é a mesma
   * instância em todo login.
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
