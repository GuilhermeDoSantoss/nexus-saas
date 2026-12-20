package com.guilhermedosantoss.nexus.bootstrap.security;

import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * HTTP security baseline: every route is denied unless a filter chain below explicitly allows it.
 *
 * <p>One chain per HTTP surface, each with an explicit {@code securityMatcher} and order, so a new
 * route can never fall into a more permissive chain by accident:
 *
 * <ol>
 *   <li>operational endpoints ({@code /actuator/**}): only the health probes are public;
 *   <li>machine-to-machine integration API ({@code /api/v1/**}): OAuth2 resource server (JWT);
 *   <li>everything else: denied. The browser surface (session, CSRF, OIDC login) and the payment
 *       notification endpoint get their own chains when those capabilities are implemented.
 * </ol>
 *
 * <p>Business authorization (roles, tenant membership) is NOT decided here. These chains only
 * establish who the caller is; use cases decide what the caller may do.
 *
 * <p>None of the current chains keeps server-side state or authenticates with a cookie, so none of
 * them enables CSRF protection: the CSRF filter would only create an HTTP session for every
 * anonymous state-changing request, which is a resource-exhaustion vector with no protective value.
 * CSRF protection is mandatory for the cookie-authenticated browser chain and must be introduced
 * together with it, never by re-enabling sessions here.
 *
 * <p>A request refused by any chain is answered with the application's error document (RFC 9457).
 * The refusal happens before Spring MVC, so each chain delegates to the MVC exception resolver
 * through {@link ProblemAuthenticationEntryPoint} and {@link ProblemAccessDeniedHandler} instead of
 * writing a body of its own; the format is defined in one place only.
 */
@Configuration(proxyBeanMethods = false)
class HttpSecurityConfiguration {

  private static final String[] PUBLIC_HEALTH_PROBES = {
    "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"
  };

  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Creates the configuration.
   *
   * @param exceptionResolver the composite MVC resolver. The qualifier is required: several beans
   *     implement the interface and only this one reaches the global exception handler
   */
  HttpSecurityConfiguration(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
    this.exceptionResolver = exceptionResolver;
  }

  /**
   * Operational endpoints. Orchestrators call the probes without credentials, so they are the only
   * public routes of the application; any other actuator path is denied even if a future
   * configuration change exposes it by mistake.
   */
  @Bean
  @Order(1)
  SecurityFilterChain managementSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/actuator/**")
        .authorizeHttpRequests(authorize ->
            authorize
                .requestMatchers(HttpMethod.GET, PUBLIC_HEALTH_PROBES)
                .permitAll()
                .anyRequest()
                .denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        // Only GET probes are permitted; there is no state-changing route to protect.
        .csrf(AbstractHttpConfigurer::disable)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * Integration API for service principals. Tokens are validated for signature, expiry, issuer and
   * audience by the {@code JwtDecoder} that Spring Boot builds from {@code
   * spring.security.oauth2.resourceserver.jwt.*}.
   *
   * <p>CSRF protection is disabled on purpose: this surface is stateless and authenticates with a
   * bearer token sent explicitly by the client, never with a cookie the browser attaches on its
   * own, so there is no ambient credential for a forged request to ride on. Do not reuse this chain
   * for cookie-authenticated routes.
   *
   * <p>Refusals keep the RFC 6750 {@code WWW-Authenticate} challenge computed by Spring Security
   * and add the error document as body.
   */
  @Bean
  @Order(2)
  SecurityFilterChain integrationApiSecurityFilterChain(HttpSecurity http) throws Exception {
    http.securityMatcher("/api/v1/**")
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .oauth2ResourceServer(resourceServer ->
            resourceServer
                .jwt(Customizer.withDefaults())
                .authenticationEntryPoint(bearerEntryPoint())
                .accessDeniedHandler(bearerAccessDeniedHandler()))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .csrf(AbstractHttpConfigurer::disable);
    return http.build();
  }

  /**
   * Catch-all chain: deny by default.
   *
   * <p>The container's internal ERROR dispatch is allowed through so that a failure produced by
   * another chain keeps its real status code. That dispatch cannot be triggered directly by a
   * client: an external request to the error path is a regular REQUEST dispatch and is denied like
   * any other route.
   */
  @Bean
  @Order(3)
  SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
    http.authorizeHttpRequests(authorize ->
            authorize
                .dispatcherTypeMatchers(DispatcherType.ERROR)
                .permitAll()
                .anyRequest()
                .denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        // Every request is denied before reaching a handler; see the class comment on CSRF.
        .csrf(AbstractHttpConfigurer::disable)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * Entry point of the chains that offer no authentication scheme. Callers of those chains are
   * always anonymous, so no access-denied handler is configured for them.
   */
  private AuthenticationEntryPoint entryPointWithoutChallenge() {
    return ProblemAuthenticationEntryPoint.withoutChallenge(exceptionResolver);
  }

  private AuthenticationEntryPoint bearerEntryPoint() {
    return new ProblemAuthenticationEntryPoint(
        new BearerTokenAuthenticationEntryPoint(), exceptionResolver);
  }

  private AccessDeniedHandler bearerAccessDeniedHandler() {
    return new ProblemAccessDeniedHandler(new BearerTokenAccessDeniedHandler(), exceptionResolver);
  }
}
