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
 * Constrói os decodificadores dos tokens do provedor de identidade sobre uma única {@link
 * BoundedKeySetSource}: os bearer tokens da API de integração e os ID tokens da entrada pelo
 * navegador ({@code IAM-02}).
 *
 * <p>Uma fonte de chaves só para os dois, de propósito: os dois tipos de token são assinados pelas
 * mesmas chaves do realm, e uma fonte única significa um só limite de frequência e um só cache.
 * Duas fontes permitiriam a um anônimo fazer a aplicação consultar o provedor com o dobro da
 * frequência ({@code SEC-06}).
 *
 * <p>Por que o decodificador do framework é substituído: o que o Spring Boot constrói a partir de
 * {@code jwk-set-uri} usa uma fonte de chaves com o limite de frequência desligado e um cliente
 * HTTP de 30 segundos, e nenhum dos dois pode ser mudado por configuração ({@code SEC-06}). Definir
 * este bean faz o decodificador autoconfigurado recuar.
 *
 * <p>Todo o resto fica como o framework faz, lido das mesmas propriedades {@code
 * spring.security.oauth2.resourceserver.jwt.*}: os algoritmos de assinatura aceitos ({@code RS256},
 * se nada for configurado), os validadores padrão (vencimento e início de validade, com a
 * tolerância de relógio do framework), o emissor e a audiência. A lista de validadores espelha a do
 * Spring Boot, com uma diferença deliberada: aqui, emissor e audiência são obrigatórios. O Spring
 * Boot pula em silêncio a conferência cuja propriedade está vazia; esta configuração se recusa a
 * subir, porque uma API de tokens sem essas conferências aceita tokens emitidos para outras
 * aplicações.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdentityProviderKeySettings.class)
class IdentityProviderKeyConfiguration {

  /** As chaves de assinatura do realm, buscadas dentro dos limites de {@code SEC-06}. */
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
   * Decodificador dos ID tokens da entrada pelo navegador. Substitui a {@link
   * OidcIdTokenDecoderFactory} do framework, que busca as chaves com um cliente HTTP próprio e sem
   * limites.
   *
   * <p>A validação é a do framework para ID tokens, sem mudança: vencimento e início de validade e,
   * depois, {@link OidcIdTokenValidator} (emissor igual ao do registro, audiência que contém o
   * cliente, {@code azp} quando presente, horário de emissão). O nonce é conferido pelo próprio
   * provedor de autenticação do framework. A conversão das claims também é a dele, então elas
   * mantêm os tipos que o usuário OIDC espera.
   *
   * <p>Um decodificador por registro, construído no primeiro uso e reaproveitado: construir um por
   * entrada repetiria o mesmo trabalho em todo callback.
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
