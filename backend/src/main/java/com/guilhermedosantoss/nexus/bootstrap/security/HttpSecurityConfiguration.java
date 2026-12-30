package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.StaticPage;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.DispatcherType;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.HeaderWriterFilter;
import org.springframework.security.web.header.writers.CrossOriginResourcePolicyHeaderWriter.CrossOriginResourcePolicy;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * HTTP security baseline: every route is denied unless a filter chain below explicitly allows it.
 *
 * <p>One chain per HTTP surface, each with an explicit {@code securityMatcher} and order, so a new
 * route can never fall into a more permissive chain by accident:
 *
 * <ol>
 *   <li>operational endpoints ({@code /actuator/**}): only the health probes are public;
 *   <li>machine-to-machine integration API ({@code /api/v1/**}): OAuth2 resource server (JWT), each
 *       operation opened by exactly one scope and everything else denied;
 *   <li>browser surface of the backend-for-frontend ({@code /app/**} and the two OIDC login
 *       routes): server-side session established by an OpenID Connect login, with CSRF protection;
 *   <li>pages of the interface and the files they load (the closed catalog of {@link StaticPage}
 *       and {@code /assets/**}): public, read-only, without session or credential;
 *   <li>{@code /webhooks/**}: what the payment provider sends (PAY-05). Without session or token:
 *       the application checks, in the request itself, the proof of who sent it;
 *   <li>everything else: denied.
 * </ol>
 *
 * <p>Business authorization (roles, tenant membership) is NOT decided here. These chains establish
 * who the caller is and, on the integration API, which capability (scope) the client was granted;
 * which organization it may act on, and what a person may do in it, is decided after the chain.
 *
 * <p>Only the browser chain keeps server-side state and authenticates with a cookie, and only it
 * needs CSRF protection. On the management, integration, webhook and catch-all chains the
 * protection is disabled: there the CSRF filter would only create an HTTP session for every
 * anonymous state-changing request, a resource-exhaustion vector with no protective value. The
 * chain of the pages keeps the framework default, which costs nothing because that chain only ever
 * sees {@code GET} and {@code HEAD}. The evidence (those chains accept no cookie, cached Basic or
 * Negotiate credentials, or token outside the {@code Authorization} header) and a tripwire that
 * fails the build when a chain gains a browser credential without CSRF protection are in {@code
 * CrossSiteRequestExposureIntegrationTest}; the review is in {@code
 * docs/security/HTTP_SECURITY_CHAINS.md}.
 *
 * <p>Abuse protection on every chain (SEC-02, ADR-019): rate limits per client address before
 * authentication and per caller after it ({@link RateLimitFilter}, {@code 429} with {@code
 * Retry-After}), and security headers: the ones of a JSON API ({@link #apiHeaders}) everywhere
 * except on the pages, which have their own ({@link #pageHeaders}). The request body limit applies
 * before any chain ({@link RequestBodyLimitFilter}).
 *
 * <p>A request refused by any chain is answered with the application's error document (RFC 9457),
 * or with a page when a person opened the address in a browser; the status is the same either way.
 * The refusal happens before Spring MVC, so each chain delegates to the MVC exception resolver
 * through {@link ProblemAuthenticationEntryPoint} and {@link ProblemAccessDeniedHandler} instead of
 * writing a body of its own; the format is defined in one place only.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RateLimitSettings.class)
class HttpSecurityConfiguration {

  private static final List<RateLimitPolicy.Stage> BOTH_STAGES =
      List.of(
          RateLimitPolicy.Stage.BEFORE_AUTHENTICATION, RateLimitPolicy.Stage.AFTER_AUTHENTICATION);

  private static final String[] PUBLIC_HEALTH_PROBES = {
    "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"
  };

  /**
   * Where a successful login lands: the start page of the interface. Fixed: a target taken from the
   * request would be an open redirect.
   */
  static final String AFTER_LOGIN_PATH = StaticPage.HOME.path();

  /** Where PagBank sends its notifications; {@code POST} only. */
  private static final String PAYMENT_NOTIFICATIONS_PATH = "/webhooks/payments/pagbank";

  /** Logout of the local session; POST only, with a CSRF token. */
  static final String LOGOUT_PATH = "/app/logout";

  private final HandlerExceptionResolver exceptionResolver;
  private final String sessionCookieName;

  /**
   * Creates the configuration.
   *
   * @param exceptionResolver the composite MVC resolver. The qualifier is required: several beans
   *     implement the interface and only this one reaches the global exception handler
   * @param sessionCookieName name of the session cookie, deleted on logout
   */
  HttpSecurityConfiguration(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver,
      @Value("${server.servlet.session.cookie.name}") String sessionCookieName) {
    this.exceptionResolver = exceptionResolver;
    this.sessionCookieName = sessionCookieName;
  }

  /**
   * Admission decisions of the rate limits, shared by every chain so each caller has one budget
   * whatever surface it calls (SEC-02, ADR-019).
   */
  @Bean
  RateLimitPolicy rateLimitPolicy(RateLimitSettings settings, Clock clock, MeterRegistry meters) {
    return new RateLimitPolicy(settings, clock, meters);
  }

  /**
   * Operational endpoints. Orchestrators call the probes without credentials, so they are the only
   * public routes of this chain (the pages of the interface and the notifications of the payment
   * provider have chains of their own); any other actuator path is denied even if a future
   * configuration change exposes it by mistake. The probes are rate limited like any anonymous
   * request: an orchestrator calls them every few seconds, far below the anonymous limit, while a
   * flood of readiness checks (each one asks the database) from one address is refused.
   */
  @Bean
  @Order(1)
  SecurityFilterChain managementSecurityFilterChain(HttpSecurity http, RateLimitPolicy rateLimits)
      throws Exception {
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
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * Integration API for service principals. Tokens are validated for signature, expiry, issuer and
   * audience by the {@code JwtDecoder} that Spring Boot builds from {@code
   * spring.security.oauth2.resourceserver.jwt.*}.
   *
   * <p>Authorization is a closed list ({@link IntegrationRouteCatalog}): each declared operation
   * requires exactly one scope, compared exactly through the {@code SCOPE_} authorities the
   * resource server derives from the {@code scope} claim; any other request is denied. A request
   * without a valid token is answered {@code 401}; a valid token without the scope of the
   * operation, or aimed at an undeclared operation, {@code 403} with the {@code insufficient_scope}
   * challenge. The scope never selects the organization: production declares the four {@code GET}
   * reads of projects and tasks ({@code API-07}), and each one takes its organization from the
   * service principal's link, checked at every request ({@code IAM-05}; see the catalog).
   *
   * <p>CSRF protection is disabled on purpose: this surface is stateless and authenticates with a
   * bearer token sent explicitly by the client, never with a cookie the browser attaches on its
   * own, so there is no ambient credential for a forged request to ride on. Do not reuse this chain
   * for cookie-authenticated routes.
   *
   * <p>Refusals carry the fixed RFC 6750 challenges of {@link BearerChallenge} and the error
   * document as body. Spring Security's own bearer entry point is not used: its challenge explains
   * why the token was refused and reflects the {@code Host} header.
   *
   * <p>Rate limits: the client address is charged before the token is validated, so signature
   * checks of a flood of forged tokens are bounded per address; the service principal is charged
   * once the token is valid. A request without a token is charged as anonymous.
   */
  @Bean
  @Order(2)
  SecurityFilterChain integrationApiSecurityFilterChain(
      HttpSecurity http, IntegrationRouteCatalog catalog, RateLimitPolicy rateLimits)
      throws Exception {
    http.securityMatcher("/api/v1/**")
        .authorizeHttpRequests(authorize -> {
          for (IntegrationRoute route : catalog.routes()) {
            authorize
                .requestMatchers(route.method(), route.pathPattern())
                .hasAuthority(route.requiredScope().authority());
          }
          // Deny by default: an operation nobody declared is closed to every token.
          authorize.anyRequest().denyAll();
        })
        .oauth2ResourceServer(resourceServer ->
            resourceServer
                .jwt(Customizer.withDefaults())
                .authenticationEntryPoint(ProblemAuthenticationEntryPoint.bearer(exceptionResolver))
                .accessDeniedHandler(ProblemAccessDeniedHandler.bearer(exceptionResolver)))
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .csrf(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterBefore(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.BEFORE_AUTHENTICATION)),
            BearerTokenAuthenticationFilter.class)
        .addFilterAfter(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.AFTER_AUTHENTICATION)),
            BearerTokenAuthenticationFilter.class);
    return http.build();
  }

  /**
   * Browser surface of the backend-for-frontend ({@code IAM-02}, ADR-004).
   *
   * <p>Login: {@code GET /oauth2/authorization/keycloak} stores the authorization request (state,
   * nonce, PKCE verifier) in a new session and redirects to the identity provider; the provider
   * returns to {@code /login/oauth2/code/keycloak}, where the code is exchanged, the ID token
   * validated and the identity registered before the session is signed in. The session id is
   * changed at that moment (session fixation). Any failure answers {@code 401 auth.login_failed}
   * (or 503 when the provider is unreachable) and leaves no signed-in session.
   *
   * <p>Tokens stay on the server, in the session, and die with it: the authorized-client store is
   * the session on purpose. Spring Boot's default store is a map in memory keyed by the user's
   * name, which would keep the tokens after logout and across sessions.
   *
   * <p>CSRF: the token is a cookie JavaScript reads ({@code XSRF-TOKEN}) and returns in the {@code
   * X-XSRF-TOKEN} header on every state-changing request; this is the framework's single-page
   * application mode, which also masks the token against BREACH. The session cookie itself stays
   * {@code HttpOnly}.
   *
   * <p>No redirect to a login page: an anonymous request to {@code /app/**} answers {@code 401} and
   * the page decides when to start a login. No request cache either, so the target after login is
   * always {@link #AFTER_LOGIN_PATH}, a page served by the chain below, and never a URL a third
   * party chose.
   *
   * <p>Session limits ({@code IAM-06}): a signed-in session ends after the idle limit without a
   * request or after the absolute limit since sign-in, whichever comes first; the next request
   * answers {@code 401 auth.session_expired} and the session is invalidated ({@link
   * BrowserSessionLifetimeFilter}).
   *
   * <p>Logout ({@code POST /app/logout}) ends the local session only and answers {@code 204}. The
   * identity provider's own session is ended by the browser at the address the session endpoint
   * publishes, which the provider may confirm with the user.
   *
   * <p>Rate limits: charged before CSRF, logout and the login filters, once the session (if any)
   * has been read, so the start of a sign-in is limited per address before it creates a session,
   * and a signed-in person is charged by identity. A refused change spends no CSRF work. A session
   * that only holds a pending sign-in expires after the idle limit, not the container timeout
   * ({@link PendingLoginRequestRepository}).
   */
  @Bean
  @Order(3)
  SecurityFilterChain browserSecurityFilterChain(
      HttpSecurity http,
      RateLimitPolicy rateLimits,
      ClientRegistrationRepository clientRegistrations,
      OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> tokenResponseClient,
      OAuth2UserService<OidcUserRequest, OidcUser> oidcUserService,
      Clock clock,
      @Value("${nexus.session.idle-timeout}") Duration idleLimit,
      @Value("${nexus.session.absolute-timeout}") Duration absoluteLimit,
      @Value("${server.servlet.session.timeout}") Duration containerTimeout)
      throws Exception {
    SimpleUrlAuthenticationSuccessHandler landing =
        new SimpleUrlAuthenticationSuccessHandler(AFTER_LOGIN_PATH);
    landing.setAlwaysUseDefaultTargetUrl(true);
    // The session id has already been changed when this runs (fixation protection happens before
    // the success handler), so the sign-in instant is written into the signed-in session. The
    // session held a pending sign-in with the short timeout of PendingLoginRequestRepository; once
    // signed in it gets the container timeout back, within which the lifetime filter enforces the
    // idle and absolute limits.
    int signedInTimeoutSeconds = Math.toIntExact(containerTimeout.toSeconds());
    AuthenticationSuccessHandler afterLogin =
        (request, response, authentication) -> {
          request.getSession().setMaxInactiveInterval(signedInTimeoutSeconds);
          BrowserSessionStart.mark(request.getSession(), clock.instant());
          landing.onAuthenticationSuccess(request, response, authentication);
        };
    BrowserSessionLifetime lifetime = new BrowserSessionLifetime(idleLimit, absoluteLimit);
    lifetime.requireContainerTimeoutCovers(containerTimeout);
    BrowserSessionLifetimeFilter sessionLifetime =
        new BrowserSessionLifetimeFilter(lifetime, clock, exceptionResolver, sessionCookieName);
    // Readable by JavaScript (that is how the token reaches the header), so it is not HttpOnly; it
    // is Secure like the session cookie and never sent on any cross-site request.
    CookieCsrfTokenRepository csrfTokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
    csrfTokens.setCookieCustomizer(cookie -> cookie.secure(true).sameSite("Strict").path("/"));

    http.securityMatcher("/app/**", "/oauth2/authorization/**", "/login/oauth2/code/**")
        .authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
        .oauth2Login(login ->
            login
                .clientRegistrationRepository(clientRegistrations)
                .authorizationEndpoint(endpoint ->
                    endpoint.authorizationRequestRepository(
                        new PendingLoginRequestRepository(idleLimit)))
                .authorizedClientRepository(new HttpSessionOAuth2AuthorizedClientRepository())
                .tokenEndpoint(token -> token.accessTokenResponseClient(tokenResponseClient))
                .userInfoEndpoint(user -> user.oidcUserService(oidcUserService))
                .successHandler(afterLogin)
                .failureHandler(new BrowserLoginFailureHandler(exceptionResolver)))
        .exceptionHandling(errors ->
            errors
                .authenticationEntryPoint(entryPointWithoutChallenge())
                .accessDeniedHandler(
                    ProblemAccessDeniedHandler.withoutChallenge(exceptionResolver)))
        .requestCache(AbstractHttpConfigurer::disable)
        // After the header writer (and still before CSRF and logout): the 401 this filter writes
        // itself for an expired session carries the same security headers as every other answer.
        .addFilterAfter(sessionLifetime, HeaderWriterFilter.class)
        .addFilterBefore(rateLimitFilter(rateLimits, BOTH_STAGES), CsrfFilter.class)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .sessionManagement(session ->
            session
                .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                .sessionFixation(fixation -> fixation.changeSessionId()))
        .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
        .logout(logout ->
            logout
                .logoutUrl(LOGOUT_PATH)
                .invalidateHttpSession(true)
                .clearAuthentication(true)
                .deleteCookies(sessionCookieName)
                .logoutSuccessHandler(
                    new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)));
    return http.build();
  }

  /**
   * Pages of the interface and the files they load ({@code WEB-01}, ADR-010).
   *
   * <p>Public on purpose, like the health probes and nothing else (what the payment provider sends
   * is permitted without a session, but has to prove where it comes from). The justification: a
   * page is the same document for every visitor and carries no data; what a signed-in person sees
   * is fetched by the page from {@code /app/api/v1}, which requires the session. Serving the
   * document to anyone therefore reveals nothing, and is what lets a visitor reach the sign-in at
   * all.
   *
   * <p>What keeps the surface small:
   *
   * <ul>
   *   <li>the matcher is the closed catalog of {@link StaticPage} plus {@code /assets/**}, and only
   *       for {@code GET} and {@code HEAD}. Any other address or method never enters this chain and
   *       is denied by the catch-all below, so a new file in the build is not a new route;
   *   <li>stateless: the chain neither reads nor creates a session. The session cookie a browser
   *       sends along with a page request is ignored, so a page request cannot keep a session
   *       alive, and the sign-out, expiry and fixation rules stay entirely in the browser chain;
   *   <li>the content security policy of documents ({@link PageResponseHeaders}), which lets a page
   *       load and call this origin only.
   * </ul>
   *
   * <p>CSRF protection stays at the framework default (enabled). It never runs a check here,
   * because no state-changing method matches this chain, and with a deferred token a read creates
   * no session; leaving it on means a route added to this matcher by mistake would be protected
   * rather than open.
   *
   * <p>Rate limit: the client address only. One page view is several requests (the document and its
   * files); charging each to the anonymous budget, sized for API calls, would refuse ordinary
   * visitors behind one shared address. The address budget still bounds a flood.
   */
  @Bean
  @Order(4)
  SecurityFilterChain staticPagesSecurityFilterChain(HttpSecurity http, RateLimitPolicy rateLimits)
      throws Exception {
    http.securityMatcher(pagesAndTheirFiles())
        .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::pageHeaders)
        .addFilterAfter(
            rateLimitFilter(rateLimits, List.of(RateLimitPolicy.Stage.BEFORE_AUTHENTICATION)),
            HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * What the payment provider sends ({@code PAY-05}, ADR-007, section 6): one operation, {@code
   * POST} of one exact path. Any other request under {@code /webhooks} is denied, so a new kind of
   * message has to be admitted here on purpose.
   *
   * <p><b>Permitted here, and not open.</b> The sender has no session and no token of ours; what
   * proves who it is signs the body, so it can only be checked with the body in hand. The
   * controller does it before anything else and answers {@code 401} without that proof.
   *
   * <p>CSRF protection is disabled on purpose: nothing on this chain reads a cookie or any other
   * credential that a browser attaches by itself, so a forged request arrives exactly as anonymous
   * as one from anywhere else, and is refused for lack of the proof.
   *
   * <p>Rate limits: the ones of an anonymous request, by address. They bound how many signatures
   * somebody can make the application check. A notification refused by them may be a loss: an open
   * payment that knows its charge is asked about anyway, but the others depend on the provider
   * sending it again. Behind a proxy, the address has to be the one of the sender ({@code
   * docs/security/RATE_LIMITING.md}), or a stranger's requests would spend the provider's share.
   */
  @Bean
  @Order(5)
  SecurityFilterChain providerNotificationSecurityFilterChain(
      HttpSecurity http, RateLimitPolicy rateLimits) throws Exception {
    http.securityMatcher("/webhooks/**")
        .authorizeHttpRequests(authorize ->
            authorize
                .requestMatchers(HttpMethod.POST, PAYMENT_NOTIFICATIONS_PATH)
                .permitAll()
                .anyRequest()
                .denyAll())
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(AbstractHttpConfigurer::disable)
        .csrf(AbstractHttpConfigurer::disable)
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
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
  @Order(6)
  SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http, RateLimitPolicy rateLimits)
      throws Exception {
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
        .headers(HttpSecurityConfiguration::apiHeaders)
        .addFilterAfter(rateLimitFilter(rateLimits, BOTH_STAGES), HeaderWriterFilter.class)
        .exceptionHandling(errors -> errors.authenticationEntryPoint(entryPointWithoutChallenge()));
    return http.build();
  }

  /**
   * Security headers of every answer, added to the framework defaults ({@code
   * X-Content-Type-Options: nosniff}, {@code X-Frame-Options: DENY}, {@code Cache-Control:
   * no-store} and HSTS on requests that arrived over HTTPS):
   *
   * <ul>
   *   <li>{@code Content-Security-Policy}: {@link ApiResponseHeaders#CONTENT_SECURITY_POLICY};
   *   <li>{@code Referrer-Policy: no-referrer}: no address of this application, which can carry an
   *       organization or project id, leaks to another site;
   *   <li>{@code Cross-Origin-Resource-Policy: same-origin}: another site cannot load these JSON
   *       documents as a resource of its own page (cross-origin read leaks such as Spectre).
   * </ul>
   */
  private static void apiHeaders(HeadersConfigurer<HttpSecurity> headers) {
    headers
        .contentSecurityPolicy(
            csp -> csp.policyDirectives(ApiResponseHeaders.CONTENT_SECURITY_POLICY))
        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
        .crossOriginResourcePolicy(
            resource -> resource.policy(CrossOriginResourcePolicy.SAME_ORIGIN));
  }

  /**
   * Security headers of a page and of the files it loads: the same as {@link #apiHeaders} except
   * for the content security policy, which here allows the page to load its own scripts, style
   * sheets, fonts and images and to call its own backend ({@link PageResponseHeaders}).
   *
   * <p>The framework's {@code Cache-Control: no-store} default stays enabled. It is written only
   * when the answer has no cache header of its own, so a page ({@code no-cache} with an entity tag)
   * and a file (immutable for a year) keep theirs, while an error of this chain, such as a file
   * that does not exist or a refusal by the rate limit, is never stored.
   */
  private static void pageHeaders(HeadersConfigurer<HttpSecurity> headers) {
    headers
        .contentSecurityPolicy(
            csp -> csp.policyDirectives(PageResponseHeaders.CONTENT_SECURITY_POLICY))
        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
        .crossOriginResourcePolicy(
            resource -> resource.policy(CrossOriginResourcePolicy.SAME_ORIGIN));
  }

  /**
   * The requests the chain of the pages handles: {@code GET} and {@code HEAD} of each page of the
   * catalog, by its exact address, and of the files under {@code /assets/}.
   */
  private static RequestMatcher pagesAndTheirFiles() {
    PathPatternRequestMatcher.Builder paths = PathPatternRequestMatcher.withDefaults();
    List<RequestMatcher> requests = new ArrayList<>();
    for (HttpMethod method : List.of(HttpMethod.GET, HttpMethod.HEAD)) {
      for (StaticPage page : StaticPage.values()) {
        requests.add(paths.matcher(method, page.path()));
      }
      requests.add(paths.matcher(method, StaticPage.ASSETS_PATH_PATTERN));
    }
    return new OrRequestMatcher(requests);
  }

  private RateLimitFilter rateLimitFilter(
      RateLimitPolicy rateLimits, List<RateLimitPolicy.Stage> stages) {
    return new RateLimitFilter(rateLimits, stages, exceptionResolver);
  }

  /**
   * Entry point of the chains that offer no authentication scheme. Callers of those chains are
   * always anonymous, so no access-denied handler is configured for them.
   */
  private AuthenticationEntryPoint entryPointWithoutChallenge() {
    return ProblemAuthenticationEntryPoint.withoutChallenge(exceptionResolver);
  }
}
