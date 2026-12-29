package com.guilhermedosantoss.nexus.bootstrap.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Decides which rate limits a request is charged against (SEC-02, ADR-019).
 *
 * <p>Who the caller is decides the key, never something the caller merely asserts:
 *
 * <ul>
 *   <li>a service principal (validated integration token): its issuer and subject;
 *   <li>a person (signed-in browser session): the issuer and subject of the ID token stored in the
 *       session at sign-in;
 *   <li>anyone else: the client address the servlet container reports, which is the TCP peer. No
 *       forwarding header is read here: trusting {@code X-Forwarded-For} without a known proxy in
 *       front would let any client pick its own key. A deployment behind a reverse proxy enables
 *       the container's forwarded-header support with the proxy's address as trusted
 *       (docs/security/RATE_LIMITING.md).
 * </ul>
 *
 * <p>The sensitive flows (sign-in start, organization creation, invitation creation and acceptance,
 * purchase of a plan) are charged first, so a request refused by their stricter limit does not also
 * spend the general budget of the caller.
 */
final class RateLimitPolicy {

  /** Stage at which the charges are computed; see {@link RateLimitSettings}. */
  enum Stage {
    BEFORE_AUTHENTICATION,
    AFTER_AUTHENTICATION
  }

  /** One limit to charge and the key to charge it to. */
  record Charge(RateLimiter limiter, String key) {}

  // Start of a browser sign-in. Each start stores an authorization request in a new server
  // session, so this is where an anonymous client could make the application hold memory.
  private static final RequestMatcher SIGN_IN_START = route(null, "/oauth2/authorization/**");
  private static final RequestMatcher ORGANIZATION_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations");
  private static final RequestMatcher INVITATION_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations/*/invitations");
  private static final RequestMatcher INVITATION_ACCEPTANCE =
      route(HttpMethod.POST, "/app/api/v1/invitations/accept");
  private static final RequestMatcher PAYMENT_CREATION =
      route(HttpMethod.POST, "/app/api/v1/organizations/*/payments");

  private static final String REFUSALS_METER = "nexus.rate.limit.refused";

  private final boolean enabled;
  private final MeterRegistry meters;
  private final RateLimiter clientAddress;
  private final RateLimiter anonymous;
  private final RateLimiter signIn;
  private final RateLimiter person;
  private final RateLimiter servicePrincipal;
  private final RateLimiter organizationCreation;
  private final RateLimiter invitationCreation;
  private final RateLimiter invitationAcceptance;
  private final RateLimiter paymentCreation;

  /**
   * Creates the policy and one limiter per limit.
   *
   * @param settings the configured limits
   * @param clock the application clock; tests move it to prove that a limited caller recovers
   * @param meters where refusals are counted, per limit
   */
  RateLimitPolicy(RateLimitSettings settings, Clock clock, MeterRegistry meters) {
    this.meters = Objects.requireNonNull(meters, "meters");
    LongSupplier nanos = () -> epochNanos(clock.instant());
    int maxKeys = settings.maxTrackedKeys();
    this.enabled = settings.enabled();
    this.clientAddress =
        new RateLimiter("client-address", settings.clientAddress(), maxKeys, nanos);
    this.anonymous = new RateLimiter("anonymous", settings.anonymous(), maxKeys, nanos);
    this.signIn = new RateLimiter("sign-in", settings.signIn(), maxKeys, nanos);
    this.person = new RateLimiter("person", settings.person(), maxKeys, nanos);
    this.servicePrincipal =
        new RateLimiter("service-principal", settings.servicePrincipal(), maxKeys, nanos);
    this.organizationCreation =
        new RateLimiter("organization-creation", settings.organizationCreation(), maxKeys, nanos);
    this.invitationCreation =
        new RateLimiter("invitation-creation", settings.invitationCreation(), maxKeys, nanos);
    this.invitationAcceptance =
        new RateLimiter("invitation-acceptance", settings.invitationAcceptance(), maxKeys, nanos);
    this.paymentCreation =
        new RateLimiter("payment-creation", settings.paymentCreation(), maxKeys, nanos);
    // Every refusal counter exists from start-up, at zero. Born with its first increment, a counter
    // gives Prometheus nothing to compare with: the first burst of refusals after a start would
    // read as no change and the alert on refusals would stay silent (OBS-07).
    Stream.of(
            clientAddress,
            anonymous,
            signIn,
            person,
            servicePrincipal,
            organizationCreation,
            invitationCreation,
            invitationAcceptance,
            paymentCreation)
        .forEach(this::refusals);
  }

  /** Limits the request is charged against at {@code stage}, most specific first. */
  List<Charge> charges(Stage stage, HttpServletRequest request) {
    if (!enabled) {
      return List.of();
    }
    String address = request.getRemoteAddr();
    return switch (stage) {
      case BEFORE_AUTHENTICATION -> List.of(new Charge(clientAddress, address));
      case AFTER_AUTHENTICATION -> afterAuthentication(request, address);
    };
  }

  /**
   * Counts one refusal by {@code limiter} ({@code nexus_rate_limit_refused_total}, OBS-02). The
   * label is the limit's name, one of nine; the key that was refused (an address or an identity) is
   * never a label, so the counter's cardinality is fixed and no caller is identified by it.
   */
  void recordRefusal(RateLimiter limiter) {
    refusals(limiter).increment();
  }

  // The one definition of the counter's name and label, shared by registration and increment.
  private Counter refusals(RateLimiter limiter) {
    return meters.counter(REFUSALS_METER, "limit", limiter.name());
  }

  private List<Charge> afterAuthentication(HttpServletRequest request, String address) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
      return List.of(new Charge(servicePrincipal, key(token.getToken())));
    }
    if (authentication != null
        && authentication.isAuthenticated()
        && authentication.getPrincipal() instanceof OidcUser user) {
      String key = user.getIssuer() + " " + user.getSubject();
      RateLimiter flow = sensitiveFlowOf(request);
      return flow == null
          ? List.of(new Charge(person, key))
          : List.of(new Charge(flow, key), new Charge(person, key));
    }
    return SIGN_IN_START.matches(request)
        ? List.of(new Charge(signIn, address), new Charge(anonymous, address))
        : List.of(new Charge(anonymous, address));
  }

  private RateLimiter sensitiveFlowOf(HttpServletRequest request) {
    if (ORGANIZATION_CREATION.matches(request)) {
      return organizationCreation;
    }
    if (INVITATION_CREATION.matches(request)) {
      return invitationCreation;
    }
    if (INVITATION_ACCEPTANCE.matches(request)) {
      return invitationAcceptance;
    }
    if (PAYMENT_CREATION.matches(request)) {
      return paymentCreation;
    }
    return null;
  }

  private static String key(Jwt token) {
    return token.getIssuer() + " " + token.getSubject();
  }

  private static RequestMatcher route(HttpMethod method, String pattern) {
    return PathPatternRequestMatcher.withDefaults().matcher(method, pattern);
  }

  // Nanoseconds since the epoch; fits in a long until the year 2262.
  private static long epochNanos(Instant instant) {
    return instant.getEpochSecond() * 1_000_000_000L + instant.getNano();
  }
}
