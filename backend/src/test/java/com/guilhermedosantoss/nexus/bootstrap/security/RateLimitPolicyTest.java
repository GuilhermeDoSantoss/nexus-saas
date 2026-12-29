package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Charge;
import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Stage;
import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Which limits a request is charged against, and to which key (SEC-02, ADR-019). The keys decide
 * who shares a budget, so this is where isolation between callers is fixed.
 */
class RateLimitPolicyTest {

  private static final String ISSUER = "https://idp.example/realms/nexus";
  private static final RateLimit LIMIT = new RateLimit(5, 5, Duration.ofMinutes(1));

  private final RateLimitPolicy policy =
      new RateLimitPolicy(settings(true), fixedClock(), new SimpleMeterRegistry());

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void everyRequestIsChargedToItsClientAddressBeforeAuthentication() {
    List<Charge> charges =
        policy.charges(Stage.BEFORE_AUTHENTICATION, request("GET", "/app/api/v1/session"));

    assertThat(names(charges)).containsExactly("client-address");
    assertThat(charges.getFirst().key()).isEqualTo("203.0.113.7");
  }

  /** The forwarding header is never trusted: the key is the TCP peer the container reports. */
  @Test
  void aForwardingHeaderDoesNotChooseTheKey() {
    MockHttpServletRequest request = request("GET", "/app/api/v1/session");
    request.addHeader("X-Forwarded-For", "198.51.100.99");

    assertThat(policy.charges(Stage.BEFORE_AUTHENTICATION, request).getFirst().key())
        .isEqualTo("203.0.113.7");
  }

  @Test
  void aPersonIsChargedByIssuerAndSubjectWhateverTheAddress() {
    signIn(person("subject-1"));

    List<Charge> charges =
        policy.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/app/api/v1/organizations"));

    assertThat(names(charges)).containsExactly("person");
    assertThat(charges.getFirst().key()).isEqualTo(ISSUER + " subject-1");
  }

  @Test
  void aServicePrincipalIsChargedByIssuerAndSubject() {
    Jwt token =
        Jwt.withTokenValue("token")
            .header("alg", "RS256")
            .issuer(ISSUER)
            .subject("service-account-1")
            .build();
    signIn(new JwtAuthenticationToken(token, AuthorityUtils.NO_AUTHORITIES));

    List<Charge> charges =
        policy.charges(
            Stage.AFTER_AUTHENTICATION,
            request("GET", "/api/v1/organizations/00000000-0000-0000-0000-000000000001/projects"));

    assertThat(names(charges)).containsExactly("service-principal");
    assertThat(charges.getFirst().key()).isEqualTo(ISSUER + " service-account-1");
  }

  @Test
  void anAnonymousRequestIsChargedToItsAddress() {
    List<Charge> charges =
        policy.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/actuator/health/readiness"));

    assertThat(names(charges)).containsExactly("anonymous");
    assertThat(charges.getFirst().key()).isEqualTo("203.0.113.7");
  }

  /**
   * An authentication that is neither a session nor a token (no such caller exists today) gets the
   * anonymous budget, never an unlimited one.
   */
  @Test
  void anUnknownKindOfAuthenticationIsChargedAsAnonymous() {
    signIn(
        UsernamePasswordAuthenticationToken.authenticated(
            "someone", null, AuthorityUtils.NO_AUTHORITIES));

    assertThat(names(policy.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/app/api/v1/x"))))
        .containsExactly("anonymous");
  }

  /** The sensitive flows are charged first, so a refusal there spends no general budget. */
  @Test
  void sensitiveFlowsAreChargedBeforeTheGeneralBudget() {
    assertThat(
            names(
                policy.charges(
                    Stage.AFTER_AUTHENTICATION, request("GET", "/oauth2/authorization/keycloak"))))
        .containsExactly("sign-in", "anonymous");

    signIn(person("subject-1"));
    assertThat(names(chargesAfter("POST", "/app/api/v1/organizations")))
        .containsExactly("organization-creation", "person");
    assertThat(
            names(
                chargesAfter(
                    "POST",
                    "/app/api/v1/organizations/00000000-0000-0000-0000-000000000001/invitations")))
        .containsExactly("invitation-creation", "person");
    assertThat(names(chargesAfter("POST", "/app/api/v1/invitations/accept")))
        .containsExactly("invitation-acceptance", "person");
    String payments = "/app/api/v1/organizations/00000000-0000-0000-0000-000000000001/payments";
    assertThat(names(chargesAfter("POST", payments))).containsExactly("payment-creation", "person");
    // Reading the same resources is not a sensitive flow. The page of a Pix reads its payment again
    // and again, so a purchase and its readings must not share the same few tokens.
    assertThat(names(chargesAfter("GET", "/app/api/v1/organizations"))).containsExactly("person");
    assertThat(names(chargesAfter("GET", payments + "/00000000-0000-4000-8000-000000000002")))
        .containsExactly("person");
  }

  /**
   * The sensitive routes are written as patterns in the policy. If a route moved, its limit would
   * silently stop applying, so each one is checked against the published contract.
   */
  @Test
  void everySensitiveRouteExistsInThePublishedContract() {
    String contract = RepositoryFiles.read("openapi/nexus-api.yaml");

    assertThat(contract)
        .contains("  /app/api/v1/organizations:\n")
        .contains("  /app/api/v1/organizations/{tenantId}/invitations:\n")
        .contains("  /app/api/v1/invitations/accept:\n")
        .contains("  /app/api/v1/organizations/{tenantId}/payments:\n")
        .contains("  /oauth2/authorization/keycloak:\n");
    assertThat(contract).contains("operationId: createOrganization");
    assertThat(contract).contains("operationId: createInvitation");
    assertThat(contract).contains("operationId: acceptInvitation");
    assertThat(contract).contains("operationId: createPayment");
  }

  @Test
  void nothingIsChargedWhenLimitsAreDisabled() {
    RateLimitPolicy disabled =
        new RateLimitPolicy(settings(false), fixedClock(), new SimpleMeterRegistry());

    assertThat(disabled.charges(Stage.BEFORE_AUTHENTICATION, request("GET", "/"))).isEmpty();
    assertThat(disabled.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/"))).isEmpty();
  }

  /**
   * Each limit's refusal counter exists at zero before any refusal. Without it Prometheus has no
   * earlier value to compare the first burst with, and the alert on refusals stays silent (OBS-07).
   */
  @Test
  void everyRefusalCounterExistsAtZeroBeforeTheFirstRefusal() {
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    RateLimitPolicy counted = new RateLimitPolicy(settings(true), fixedClock(), meters);

    assertThat(meters.find("nexus.rate.limit.refused").counters())
        .allSatisfy(counter -> assertThat(counter.count()).isZero())
        .extracting(counter -> counter.getId().getTag("limit"))
        .containsExactlyInAnyOrder(
            "client-address",
            "anonymous",
            "sign-in",
            "person",
            "service-principal",
            "organization-creation",
            "invitation-creation",
            "invitation-acceptance",
            "payment-creation");

    counted.recordRefusal(
        counted.charges(Stage.BEFORE_AUTHENTICATION, request("GET", "/")).getFirst().limiter());
    assertThat(
            meters.get("nexus.rate.limit.refused").tag("limit", "client-address").counter().count())
        .as("the refusal increments the registered series, not another one")
        .isEqualTo(1);
    assertThat(meters.find("nexus.rate.limit.refused").counters()).hasSize(9);
  }

  private List<Charge> chargesAfter(String method, String path) {
    return policy.charges(Stage.AFTER_AUTHENTICATION, request(method, path));
  }

  private static List<String> names(List<Charge> charges) {
    return charges.stream().map(charge -> charge.limiter().name()).toList();
  }

  private static MockHttpServletRequest request(String method, String path) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, path);
    request.setRemoteAddr("203.0.113.7");
    return request;
  }

  private static Authentication person(String subject) {
    OidcIdToken idToken =
        new OidcIdToken(
            "id-token",
            Instant.parse("2026-12-26T10:00:00Z"),
            Instant.parse("2026-12-26T11:00:00Z"),
            Map.of("iss", ISSUER, "sub", subject));
    DefaultOidcUser user = new DefaultOidcUser(AuthorityUtils.NO_AUTHORITIES, idToken);
    return UsernamePasswordAuthenticationToken.authenticated(
        user, null, AuthorityUtils.NO_AUTHORITIES);
  }

  private static void signIn(Authentication authentication) {
    SecurityContextHolder.getContext().setAuthentication(authentication);
  }

  private static RateLimitSettings settings(boolean enabled) {
    return new RateLimitSettings(
        enabled, 100, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT);
  }

  private static Clock fixedClock() {
    return Clock.fixed(Instant.parse("2026-12-26T12:00:00Z"), ZoneOffset.UTC);
  }
}
