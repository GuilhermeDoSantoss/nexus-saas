package com.guilhermedosantoss.nexus.bootstrap.security;

import com.nimbusds.jose.jwk.source.JWKSetBasedJWKSource;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenDecoderFactory;
import org.springframework.security.oauth2.client.oidc.authentication.OidcIdTokenValidator;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtDecoderFactory;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

/**
 * Builds the decoders of the identity provider's tokens on top of one {@link BoundedKeySetSource}:
 * the integration API's bearer tokens and the ID tokens of the browser login ({@code IAM-02}).
 *
 * <p>One key source for both, on purpose: both token kinds are signed by the same realm keys, and a
 * single source means a single rate limit and a single cache. Two sources would let an anonymous
 * caller make the application query the provider twice as often ({@code SEC-06}).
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

  /** The realm's signing keys, fetched within the limits of {@code SEC-06}. */
  @Bean
  JWKSource<SecurityContext> identityProviderKeys(
      OAuth2ResourceServerProperties properties, IdentityProviderKeySettings settings) {
    URI keySetLocation = URI.create(required(properties.getJwt().getJwkSetUri(), "jwk-set-uri"));
    return new JWKSetBasedJWKSource<>(
        new BoundedKeySetSource(new HttpKeySetFetcher(keySetLocation, settings), settings));
  }

  @Bean
  JwtDecoder jwtDecoder(
      OAuth2ResourceServerProperties properties, JWKSource<SecurityContext> identityProviderKeys) {
    OAuth2ResourceServerProperties.Jwt jwt = properties.getJwt();
    NimbusJwtDecoder decoder = decoder(identityProviderKeys, jwt);
    decoder.setJwtValidator(validator(jwt));
    return decoder;
  }

  /**
   * Decoder of the browser login's ID tokens. Replaces the framework's {@link
   * OidcIdTokenDecoderFactory}, which fetches the keys with an unbounded HTTP client of its own.
   *
   * <p>Validation is the framework's for ID tokens, unchanged: expiry and not-before, then {@link
   * OidcIdTokenValidator} (issuer equal to the registration's, audience containing the client,
   * {@code azp} when present, issue time). The nonce is checked by the login provider itself. The
   * claim conversion is the framework's too, so claims keep the types the OIDC user expects.
   *
   * <p>One decoder per registration, built on first use and reused: building one per login would
   * repeat the same work on every callback.
   */
  @Bean
  JwtDecoderFactory<ClientRegistration> idTokenDecoderFactory(
      OAuth2ResourceServerProperties properties, JWKSource<SecurityContext> identityProviderKeys) {
    OAuth2ResourceServerProperties.Jwt jwt = properties.getJwt();
    Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();
    return registration ->
        decoders.computeIfAbsent(
            registration.getRegistrationId(),
            id -> {
              NimbusJwtDecoder decoder = decoder(identityProviderKeys, jwt);
              decoder.setClaimSetConverter(
                  OidcIdTokenDecoderFactory.createDefaultClaimTypeConverter());
              decoder.setJwtValidator(
                  new DelegatingOAuth2TokenValidator<>(
                      new JwtTimestampValidator(), new OidcIdTokenValidator(registration)));
              return decoder;
            });
  }

  private static NimbusJwtDecoder decoder(
      JWKSource<SecurityContext> keys, OAuth2ResourceServerProperties.Jwt jwt) {
    return NimbusJwtDecoder.withJwkSource(keys)
        .jwsAlgorithms(
            algorithms -> jwt.getJwsAlgorithms().forEach(name -> algorithms.add(algorithm(name))))
        .build();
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
