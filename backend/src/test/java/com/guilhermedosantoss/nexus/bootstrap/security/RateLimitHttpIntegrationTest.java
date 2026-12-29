package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

/**
 * Rate limits through real HTTP requests (SEC-02, ADR-019), with small limits in a context of its
 * own so each one can be exhausted in a few requests.
 *
 * <p>Every limit here refills slowly (one hour for the whole burst), so a test controls exactly
 * when a caller recovers: by moving the application clock. Before each test the clock moves two
 * hours forward, which refills every bucket of the context; it is never moved backwards in this
 * class, because a bucket that saw a later time would then wait for the real clock to catch up.
 *
 * <p>All requests come from the loopback address, so they share the client-address budget (60);
 * each test stays below it except the one that exhausts it on purpose.
 */
@IntegrationTest
@TestPropertySource(
    properties = {
      "nexus.rate-limit.client-address.burst=60",
      "nexus.rate-limit.client-address.requests=60",
      "nexus.rate-limit.client-address.per=1h",
      "nexus.rate-limit.anonymous.burst=8",
      "nexus.rate-limit.anonymous.requests=8",
      "nexus.rate-limit.anonymous.per=1h",
      "nexus.rate-limit.sign-in.burst=3",
      "nexus.rate-limit.sign-in.requests=3",
      "nexus.rate-limit.sign-in.per=1h",
      "nexus.rate-limit.person.burst=5",
      "nexus.rate-limit.person.requests=5",
      "nexus.rate-limit.person.per=1h",
      "nexus.rate-limit.service-principal.burst=5",
      "nexus.rate-limit.service-principal.requests=5",
      "nexus.rate-limit.service-principal.per=1h",
      "nexus.rate-limit.organization-creation.burst=2",
      "nexus.rate-limit.organization-creation.requests=2",
      "nexus.rate-limit.organization-creation.per=1h",
      "nexus.rate-limit.invitation-creation.burst=2",
      "nexus.rate-limit.invitation-creation.requests=2",
      "nexus.rate-limit.invitation-creation.per=1h",
      "nexus.rate-limit.invitation-acceptance.burst=2",
      "nexus.rate-limit.invitation-acceptance.requests=2",
      "nexus.rate-limit.invitation-acceptance.per=1h",
      "nexus.rate-limit.payment-creation.burst=2",
      "nexus.rate-limit.payment-creation.requests=2",
      "nexus.rate-limit.payment-creation.per=1h"
    })
class RateLimitHttpIntegrationTest {

  private static final String LIVENESS = "/actuator/health/liveness";
  private static final String SESSION = BrowserSession.SESSION_PATH;
  private static final String ORGANIZATIONS = "/app/api/v1/organizations";

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MutableClock clock;

  RateLimitHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @BeforeEach
  void refillEveryBucket() {
    clock.advance(Duration.ofHours(2));
  }

  /**
   * Anonymous callers are limited per address. The refusal follows the error contract, carries the
   * security headers and a {@code Retry-After} after which the caller is admitted again.
   */
  @Test
  void anAnonymousCallerIsRefusedThenAdmittedAfterTheAdvertisedWait() {
    for (int i = 0; i < 8; i++) {
      assertThat(http.get(LIVENESS).statusCode()).isEqualTo(200);
    }

    HttpResponse<String> refused = http.get(LIVENESS);

    assertThat(refused.statusCode()).isEqualTo(429);
    ProblemDocument problem = ProblemDocument.of(refused);
    assertThat(problem.type()).isEqualTo("/problems/too-many-requests");
    assertThat(problem.code()).isEqualTo("request.rate_limited");
    assertThat(refused.headers().firstValue("X-Correlation-Id")).hasValue(problem.correlationId());
    assertThat(refused.headers().firstValue("Content-Security-Policy")).isPresent();
    long retryAfter = Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow());
    // One token of 8 per hour takes 450 s; real time passing during the test only shortens it.
    assertThat(retryAfter).isBetween(440L, 450L);

    clock.advance(Duration.ofSeconds(retryAfter - 5));
    assertThat(http.get(LIVENESS).statusCode()).isEqualTo(429);
    clock.advance(Duration.ofSeconds(5));
    assertThat(http.get(LIVENESS).statusCode()).isEqualTo(200);
  }

  /**
   * A person whose address ran out of requests is shown a page, not JSON, with the same status and
   * the same wait. It carries one content security policy, the one that lets it load its styles.
   */
  @Test
  void aPersonRefusedByTheLimitIsShownAPage() {
    Map<String, String> browser = Map.of("Accept", "text/html,*/*;q=0.8");
    for (int i = 0; i < 60; i++) {
      http.get("/home");
    }

    HttpResponse<String> refused = http.exchange("GET", "/home", browser, null);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.body()).contains("Unavailable error fixture");
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    assertThat(refused.headers().allValues("Content-Security-Policy"))
        .containsExactly(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(refused.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
  }

  /**
   * Isolation: a person is limited by identity, never by organization. Alice spends her whole
   * budget on requests aimed at Bob's organization, which she cannot see; Bob's budget is intact
   * and he keeps working in his organization.
   */
  @Test
  void aPersonExhaustingTheirBudgetDoesNotSlowDownAnotherOrganization() {
    BrowserSession alice = signedIn("rate-limit-alice-" + UUID.randomUUID());
    BrowserSession bob = signedIn("rate-limit-bob-" + UUID.randomUUID());
    String bobsOrganization = createOrganization(bob);

    int admitted = 0;
    HttpResponse<String> response;
    do {
      response = alice.get(ORGANIZATIONS + "/" + bobsOrganization);
      admitted += response.statusCode() == 429 ? 0 : 1;
    } while (response.statusCode() != 429 && admitted <= 5);

    // The landing request after sign-in spent one of Alice's five tokens.
    assertThat(admitted).isEqualTo(4);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.rate_limited");
    // Bob spent two (landing request, organization creation): three remain, all admitted.
    for (int i = 0; i < 3; i++) {
      assertThat(bob.get(ORGANIZATIONS + "/" + bobsOrganization).statusCode()).isEqualTo(200);
    }
    assertThat(bob.get(ORGANIZATIONS + "/" + bobsOrganization).statusCode()).isEqualTo(429);
  }

  /** Service principals are limited per principal; another principal is unaffected. */
  @Test
  void aServicePrincipalIsLimitedAndAnotherOneIsNot() {
    String route = "/api/v1/organizations/" + UUID.randomUUID() + "/projects";
    String first =
        identityProvider.tokenForServicePrincipal(
            "rate-limit-client-" + UUID.randomUUID(), "projects:read", Map.of());
    String second =
        identityProvider.tokenForServicePrincipal(
            "rate-limit-client-" + UUID.randomUUID(), "projects:read", Map.of());

    for (int i = 0; i < 5; i++) {
      assertThat(http.getWithBearerToken(route, first).statusCode()).isNotEqualTo(429);
    }
    HttpResponse<String> refused = http.getWithBearerToken(route, first);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    assertThat(http.getWithBearerToken(route, second).statusCode()).isNotEqualTo(429);
  }

  /**
   * Forged tokens are charged to the client address before their signature is checked, so a flood
   * of them from one address stops costing signature checks once the address budget is spent.
   */
  @Test
  void forgedTokensFromOneAddressAreRefusedBeforeValidationOnceTheBudgetIsSpent() {
    String route = "/api/v1/organizations/" + UUID.randomUUID() + "/projects";
    int refusedAsInvalid = 0;
    HttpResponse<String> response;
    do {
      response = http.getWithBearerToken(route, "forged-token");
      refusedAsInvalid += response.statusCode() == 401 ? 1 : 0;
    } while (response.statusCode() == 401 && refusedAsInvalid <= 60);

    assertThat(refusedAsInvalid).isEqualTo(60);
    assertThat(response.statusCode()).isEqualTo(429);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.rate_limited");
  }

  /**
   * One page view is several requests (the document and the files it loads), so the pages are
   * charged to the client address only, never to the anonymous budget sized for API calls: sixty
   * requests for pages and files are answered where the ninth anonymous API call is refused. The
   * address budget still bounds them, and the refusal carries the policy of documents and is never
   * stored by the browser in place of the page.
   */
  @Test
  void pagesAndTheirFilesAreLimitedByTheClientAddressOnly() {
    List<String> pageView = List.of("/", "/assets/fixture-style.css", "/assets/fixture-app.js");
    for (int request = 0; request < 60; request++) {
      assertThat(http.get(pageView.get(request % pageView.size())).statusCode())
          .as("request %d of the address budget", request + 1)
          .isEqualTo(200);
    }

    HttpResponse<String> refused = http.get("/home");

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(ProblemDocument.of(refused).code()).isEqualTo("request.rate_limited");
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    assertThat(refused.headers().firstValue("Content-Security-Policy"))
        .hasValue(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(refused.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
    assertThat(refused.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * A sensitive flow has a stricter budget of its own. Its refusal does not spend the person's
   * general budget, so the person keeps using the rest of the product.
   */
  @Test
  void invitationAcceptanceHasItsOwnStricterBudget() {
    BrowserSession carol = signedIn("rate-limit-carol-" + UUID.randomUUID());
    String token = carol.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    String body = "{\"token\":\"no-such-invitation\"}";

    for (int i = 0; i < 2; i++) {
      HttpResponse<String> attempt =
          carol.send(
              "POST",
              "/app/api/v1/invitations/accept",
              Map.of(BrowserSession.CSRF_HEADER, token),
              body);
      assertThat(attempt.statusCode()).isNotEqualTo(429);
    }
    HttpResponse<String> refused =
        carol.send(
            "POST",
            "/app/api/v1/invitations/accept",
            Map.of(BrowserSession.CSRF_HEADER, token),
            body);

    assertThat(refused.statusCode()).isEqualTo(429);
    // Of five person tokens, the landing request and the two admitted attempts spent three; the
    // refusal spent none, so two remain.
    for (int i = 0; i < 2; i++) {
      assertThat(carol.get(SESSION).statusCode()).isEqualTo(200);
    }
    assertThat(carol.get(SESSION).statusCode()).isEqualTo(429);
  }

  /**
   * Purchases have the budget of a person who changes their mind, not of a script: the third is
   * refused before the application asks the provider for anything, and the page that follows a
   * charge keeps reading it.
   */
  @Test
  void purchasesHaveTheirOwnStricterBudget() {
    BrowserSession erin = signedIn("rate-limit-erin-" + UUID.randomUUID());
    String organization = createOrganization(erin);

    assertThat(purchase(erin, organization).statusCode()).isEqualTo(201);
    assertThat(purchase(erin, organization).statusCode()).isEqualTo(201);
    HttpResponse<String> refused = purchase(erin, organization);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    // The landing request, the organization and two purchases spent four of five tokens.
    assertThat(erin.get(ORGANIZATIONS + "/" + organization).statusCode()).isEqualTo(200);
  }

  /**
   * Starting a sign-in is limited per address, and a refused start creates no server session (the
   * limit is checked before the login filter stores the authorization request).
   */
  @Test
  void signInStartsAreLimitedPerAddressAndARefusedStartCreatesNoSession() {
    for (int i = 0; i < 3; i++) {
      assertThat(http.get(BrowserSession.LOGIN_PATH).statusCode()).isEqualTo(302);
    }

    HttpResponse<String> refused = http.get(BrowserSession.LOGIN_PATH);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * Concurrency: 20 simultaneous requests of one person with four tokens left (a burst of 5, one
   * spent by the landing request) admit exactly 4. The bucket is updated with compare-and-set, so
   * no token is spent twice under contention.
   */
  @Test
  void simultaneousRequestsOfOnePersonAdmitExactlyTheBurst() throws Exception {
    BrowserSession dave = signedIn("rate-limit-dave-" + UUID.randomUUID());
    String cookie =
        BrowserSession.SESSION_COOKIE
            + "="
            + dave.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
    int requests = 20;
    CountDownLatch start = new CountDownLatch(1);
    List<Callable<Integer>> calls = new ArrayList<>();
    for (int i = 0; i < requests; i++) {
      calls.add(() -> {
        start.await();
        return http.exchange("GET", SESSION, Map.of("Cookie", cookie), null).statusCode();
      });
    }
    ExecutorService pool = Executors.newFixedThreadPool(requests);
    try {
      List<Future<Integer>> outcomes = new ArrayList<>();
      for (Callable<Integer> call : calls) {
        outcomes.add(pool.submit(call));
      }
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> outcome : outcomes) {
        statuses.add(outcome.get());
      }
      assertThat(statuses).filteredOn(status -> status == 200).hasSize(4);
      assertThat(statuses).filteredOn(status -> status == 429).hasSize(16);
    } finally {
      pool.shutdownNow();
    }
  }

  private BrowserSession signedIn(String subject) {
    BrowserSession session = new BrowserSession(port);
    assertThat(session.signIn(identityProvider, subject).statusCode()).isEqualTo(302);
    // The landing request of the sign-in gives the browser its CSRF cookie.
    assertThat(session.get(SESSION).statusCode()).isEqualTo(200);
    return session;
  }

  /** The same open Pix each time, whatever the key: what is measured is the limit. */
  private static HttpResponse<String> purchase(BrowserSession owner, String organization) {
    return owner.send(
        "POST",
        ORGANIZATIONS + "/" + organization + "/payments",
        Map.of(
            BrowserSession.CSRF_HEADER,
            owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            UUID.randomUUID().toString()),
        "{\"plan\":\"PRO\",\"method\":\"PIX\"}");
  }

  private static String createOrganization(BrowserSession owner) {
    String slug = "rate-limit-" + UUID.randomUUID().toString().substring(0, 8);
    HttpResponse<String> created =
        owner.send(
            "POST",
            ORGANIZATIONS,
            Map.of(
                BrowserSession.CSRF_HEADER,
                owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
                "Idempotency-Key",
                UUID.randomUUID().toString()),
            "{\"name\":\"Rate limit\",\"slug\":\"" + slug + "\"}");
    assertThat(created.statusCode()).isEqualTo(201);
    String location = created.headers().firstValue("Location").orElseThrow();
    return location.substring(location.lastIndexOf('/') + 1);
  }
}
