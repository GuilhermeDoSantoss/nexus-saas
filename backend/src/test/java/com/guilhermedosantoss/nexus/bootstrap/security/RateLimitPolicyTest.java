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
 * Em quais limites uma requisição é contada, e com qual chave (SEC-02, ADR-019). As chaves decidem
 * quem divide um limite, então é aqui que o isolamento entre chamadores é fixado.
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

  /**
   * O cabeçalho de encaminhamento nunca é acreditado: a chave é o endereço da conexão TCP que o
   * container informa.
   */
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
   * Uma autenticação que não é sessão nem token (ninguém chama assim hoje) recebe o limite anônimo,
   * nunca um sem fim.
   */
  @Test
  void anUnknownKindOfAuthenticationIsChargedAsAnonymous() {
    signIn(
        UsernamePasswordAuthenticationToken.authenticated(
            "someone", null, AuthorityUtils.NO_AUTHORITIES));

    assertThat(names(policy.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/app/api/v1/x"))))
        .containsExactly("anonymous");
  }

  /** Os fluxos sensíveis são contados primeiro, então uma recusa ali não gasta o limite geral. */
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
    assertThat(
            names(
                chargesAfter(
                    "POST",
                    "/app/api/v1/organizations/00000000-0000-0000-0000-000000000001/card-authentications")))
        .containsExactly("card-authentication", "person");
    // Ler os mesmos recursos não é um fluxo sensível. A página de um Pix lê o pagamento dela várias
    // vezes, então a compra e as leituras não podem dividir as mesmas poucas vagas.
    assertThat(names(chargesAfter("GET", "/app/api/v1/organizations"))).containsExactly("person");
    assertThat(names(chargesAfter("GET", payments + "/00000000-0000-4000-8000-000000000002")))
        .containsExactly("person");
  }

  /**
   * As rotas sensíveis são escritas como padrões na política. Se uma mudasse de lugar, o limite
   * dela deixaria de valer em silêncio, então cada uma é conferida contra o contrato publicado.
   */
  @Test
  void everySensitiveRouteExistsInThePublishedContract() {
    String contract = RepositoryFiles.read("openapi/nexus-api.yaml");

    assertThat(contract)
        .contains("  /app/api/v1/organizations:\n")
        .contains("  /app/api/v1/organizations/{tenantId}/invitations:\n")
        .contains("  /app/api/v1/invitations/accept:\n")
        .contains("  /app/api/v1/organizations/{tenantId}/payments:\n")
        .contains("  /app/api/v1/organizations/{tenantId}/card-authentications:\n")
        .contains("  /oauth2/authorization/keycloak:\n");
    assertThat(contract).contains("operationId: createOrganization");
    assertThat(contract).contains("operationId: createInvitation");
    assertThat(contract).contains("operationId: acceptInvitation");
    assertThat(contract).contains("operationId: createPayment");
    assertThat(contract).contains("operationId: openCardAuthentication");
  }

  @Test
  void nothingIsChargedWhenLimitsAreDisabled() {
    RateLimitPolicy disabled =
        new RateLimitPolicy(settings(false), fixedClock(), new SimpleMeterRegistry());

    assertThat(disabled.charges(Stage.BEFORE_AUTHENTICATION, request("GET", "/"))).isEmpty();
    assertThat(disabled.charges(Stage.AFTER_AUTHENTICATION, request("GET", "/"))).isEmpty();
  }

  /**
   * O contador de recusas de cada limite existe em zero antes de qualquer recusa. Sem isso o
   * Prometheus não tem com o que comparar a primeira rajada, e o alerta de recusas fica calado
   * (OBS-07).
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
            "payment-creation",
            "card-authentication");

    counted.recordRefusal(
        counted.charges(Stage.BEFORE_AUTHENTICATION, request("GET", "/")).getFirst().limiter());
    assertThat(
            meters.get("nexus.rate.limit.refused").tag("limit", "client-address").counter().count())
        .as("the refusal increments the registered series, not another one")
        .isEqualTo(1);
    assertThat(meters.find("nexus.rate.limit.refused").counters()).hasSize(10);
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
        enabled, 100, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT, LIMIT);
  }

  private static Clock fixedClock() {
    return Clock.fixed(Instant.parse("2026-12-26T12:00:00Z"), ZoneOffset.UTC);
  }
}
