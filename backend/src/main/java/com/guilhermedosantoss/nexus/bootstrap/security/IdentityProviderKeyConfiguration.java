package com.guilhermedosantoss.nexus.bootstrap.security;

import com.nimbusds.jose.jwk.source.JWKSetBasedJWKSource;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

/**
 * Builds the decoder of the integration API's bearer tokens on top of {@link BoundedKeySetSource}.
 *
 * <p>Why the framework's decoder is replaced: the decoder Spring Boot builds from {@code
 * jwk-set-uri} uses a key source with rate limiting switched off and a 30-second HTTP client, and
 * neither can be changed through configuration ({@code SEC-06}). Defining this bean makes the
 * auto-configured decoder back off.
 *
 * <p>Everything else stays as the framework does it, read from the same {@code
 * spring.security.oauth2.resourceserver.jwt.*} properties: accepted signature algorithms ({@code
 * RS256} unless configured), the default validators (expiry and not-before with the framework's
 * clock skew), the issuer and the audience. The validator list mirrors Spring Boot's, with one
 * deliberate difference: issuer and audience are mandatory here. Spring Boot silently skips a check
 * whose property is empty; this configuration refuses to start instead, because a token API without
 * those checks accepts tokens issued for other applications.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProviderKeySettings.class)
class IdentityProviderKeyConfiguration {

  @Bean
  JwtDecoder jwtDecoder(
      OAuth2ResourceServerProperties properties, IdentityProviderKeySettings settings) {
    OAuth2ResourceServerProperties.Jwt jwt = properties.getJwt();
    URI keySetLocation = URI.create(required(jwt.getJwkSetUri(), "jwk-set-uri"));

    BoundedKeySetSource keys =
        new BoundedKeySetSource(new HttpKeySetFetcher(keySetLocation, settings), settings);
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSource(new JWKSetBasedJWKSource<>(keys))
            .jwsAlgorithms(algorithms ->
                jwt.getJwsAlgorithms().forEach(name -> algorithms.add(algorithm(name))))
            .build();
    decoder.setJwtValidator(validator(jwt));
    return decoder;
  }

  private static OAuth2TokenValidator<Jwt> validator(OAuth2ResourceServerProperties.Jwt jwt) {
    List<String> audiences = List.copyOf(jwt.getAudiences());
    if (audiences.isEmpty()) {
      throw new IllegalStateException(
          "spring.security.oauth2.resourceserver.jwt.audiences must not be empty");
    }
    List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
    validators.add(new JwtIssuerValidator(required(jwt.getIssuerUri(), "issuer-uri")));
    validators.add(
        new JwtClaimValidator<List<String>>(
            JwtClaimNames.AUD,
            presented -> presented != null && !Collections.disjoint(presented, audiences)));
    return JwtValidators.createDefaultWithValidators(validators);
  }

  private static SignatureAlgorithm algorithm(String name) {
    SignatureAlgorithm algorithm = SignatureAlgorithm.from(name);
    if (algorithm == null) {
      throw new IllegalStateException("Unsupported JWS algorithm in configuration: " + name);
    }
    return algorithm;
  }

  private static String required(String value, String property) {
    if (!StringUtils.hasText(value)) {
      throw new IllegalStateException(
          "spring.security.oauth2.resourceserver.jwt." + property + " must be set");
    }
    return value;
  }
}
