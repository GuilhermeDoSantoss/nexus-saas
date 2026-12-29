package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The rate limits a deployment really has (SEC-02, ADR-019): this context runs with the values of
 * the packaged {@code application.yaml}, read from the file, not repeated here. The other
 * integration tests raise the limits out of the way and {@link RateLimitHttpIntegrationTest} proves
 * the mechanism with small ones; neither would notice a production value changed by mistake.
 *
 * <p>Organization creation is the subject because it is the strictest budget: 5 at once, then one
 * every 6 minutes. Time passes by moving the application clock, always forward. Each test uses
 * people of its own, so the tests do not share a budget.
 */
@IntegrationTest
class ProductionRateLimitsIntegrationTest {

  private static final String ORGANIZATIONS = "/app/api/v1/organizations";
  private static final int BURST = 5;
  private static final Duration ONE_TOKEN = Duration.ofMinutes(6);

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MutableClock clock;
  @Autowired private RateLimitSettings settings;

  ProductionRateLimitsIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  /** Puts the packaged values back in front of the ones the integration profile raises. */
  @DynamicPropertySource
  static void limitsOfThePackagedApplication(DynamicPropertyRegistry registry) throws IOException {
    List<PropertySource<?>> packaged =
        new YamlPropertySourceLoader()
            .load("packaged application.yaml", new ClassPathResource("application.yaml"));
    for (PropertySource<?> source : packaged) {
      for (String name : ((EnumerablePropertySource<?>) source).getPropertyNames()) {
        if (name.startsWith("nexus.rate-limit.")) {
          registry.add(name, () -> source.getProperty(name));
        }
      }
    }
  }

  /** The approved values. Changing one is a product and security decision, made here on purpose. */
  @Test
  void theApplicationRunsWithTheApprovedLimits() {
    assertThat(settings)
        .isEqualTo(
            new RateLimitSettings(
                true,
                50_000,
                new RateLimit(200, 100, Duration.ofSeconds(1)),
                new RateLimit(60, 120, Duration.ofMinutes(1)),
                new RateLimit(30, 30, Duration.ofMinutes(1)),
                new RateLimit(300, 1200, Duration.ofMinutes(1)),
                new RateLimit(300, 3000, Duration.ofMinutes(1)),
                new RateLimit(5, 10, Duration.ofHours(1)),
                new RateLimit(30, 100, Duration.ofHours(1)),
                new RateLimit(10, 20, Duration.ofMinutes(1)),
                new RateLimit(5, 20, Duration.ofHours(1))));
  }

  /**
   * Exhaustion, advertised wait and recovery: the sixth organization is refused and creates
   * nothing, the person keeps using the product, and after exactly the advertised wait the same
   * request (same idempotency key) is admitted, once.
   */
  @Test
  void theSixthOrganizationIsRefusedUntilTheAdvertisedWaitPasses() {
    BrowserSession person = signedIn("production-limit-wait");
    for (int i = 0; i < BURST; i++) {
      assertThat(create(person, UUID.randomUUID()).statusCode()).isEqualTo(201);
    }

    UUID sixth = UUID.randomUUID();
    HttpResponse<String> refused = create(person, sixth);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(ProblemDocument.of(refused).code()).isEqualTo("request.rate_limited");
    long retryAfter = Long.parseLong(refused.headers().firstValue("Retry-After").orElseThrow());
    // One token takes 360 s; the real time the six requests took only shortens the wait.
    assertThat(retryAfter).isBetween(ONE_TOKEN.toSeconds() - 30, ONE_TOKEN.toSeconds());
    HttpResponse<String> own = person.get(ORGANIZATIONS);
    assertThat(own.statusCode()).as("the rest of the product stays available").isEqualTo(200);
    assertThat(own.body().split("\"slug\"", -1)).as("the refused one is absent").hasSize(BURST + 1);

    clock.advance(Duration.ofSeconds(retryAfter - 5));
    assertThat(create(person, sixth).statusCode()).isEqualTo(429);
    clock.advance(Duration.ofSeconds(5));
    assertThat(create(person, sixth).statusCode()).isEqualTo(201);
    assertThat(create(person, UUID.randomUUID()).statusCode())
        .as("one token came back, not the whole burst")
        .isEqualTo(429);
  }

  /** What a script that never stops trying obtains: the burst and ten more, 15 in one hour. */
  @Test
  void aPersonWhoKeepsTryingCreatesFifteenOrganizationsInTheFirstHour() {
    BrowserSession person = signedIn("production-limit-hour");
    int created = 0;
    for (int elapsed = 0; elapsed <= 10; elapsed++) {
      if (elapsed > 0) {
        clock.advance(ONE_TOKEN);
      }
      while (create(person, UUID.randomUUID()).statusCode() == 201) {
        created++;
      }
    }

    assertThat(created).isEqualTo(15);
  }

  /** Twelve simultaneous creations of one person: exactly the burst is admitted. */
  @Test
  void simultaneousCreationsAdmitExactlyTheBurst() throws Exception {
    BrowserSession person = signedIn("production-limit-concurrent");
    Map<String, String> credentials = credentials(person);
    int requests = 12;
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(requests);
    try {
      List<Future<Integer>> outcomes = new ArrayList<>();
      for (int i = 0; i < requests; i++) {
        outcomes.add(
            pool.submit(() -> {
              start.await();
              return new HttpProbe(port)
                  .exchange("POST", ORGANIZATIONS, withKey(credentials, UUID.randomUUID()), body())
                  .statusCode();
            }));
      }
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> outcome : outcomes) {
        statuses.add(outcome.get());
      }
      assertThat(statuses).filteredOn(status -> status == 201).hasSize(BURST);
      assertThat(statuses).filteredOn(status -> status == 429).hasSize(requests - BURST);
    } finally {
      pool.shutdownNow();
    }
  }

  /** One person's exhausted budget costs another person nothing: the full burst is theirs. */
  @Test
  void anotherPersonKeepsTheirWholeBudget() {
    BrowserSession exhausted = signedIn("production-limit-exhausted");
    BrowserSession other = signedIn("production-limit-other");
    for (int i = 0; i < BURST; i++) {
      assertThat(create(exhausted, UUID.randomUUID()).statusCode()).isEqualTo(201);
    }
    assertThat(create(exhausted, UUID.randomUUID()).statusCode()).isEqualTo(429);

    for (int i = 0; i < BURST; i++) {
      assertThat(create(other, UUID.randomUUID()).statusCode()).isEqualTo(201);
    }
    assertThat(create(other, UUID.randomUUID()).statusCode()).isEqualTo(429);
  }

  private BrowserSession signedIn(String name) {
    BrowserSession session = new BrowserSession(port);
    assertThat(session.signIn(identityProvider, name + "-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    // The landing request of the sign-in gives the browser its CSRF cookie.
    assertThat(session.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    return session;
  }

  private static HttpResponse<String> create(BrowserSession person, UUID idempotencyKey) {
    // The payload follows from the key, so repeating a key repeats the same request.
    String slug = "limite-" + idempotencyKey.toString().substring(0, 13);
    return person.send(
        "POST",
        ORGANIZATIONS,
        Map.of(
            BrowserSession.CSRF_HEADER,
            person.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            idempotencyKey.toString()),
        "{\"name\":\"Limite\",\"slug\":\"" + slug + "\"}");
  }

  private static String body() {
    String slug = "limite-" + UUID.randomUUID().toString().substring(0, 13);
    return "{\"name\":\"Limite\",\"slug\":\"" + slug + "\"}";
  }

  private static Map<String, String> credentials(BrowserSession person) {
    String session = person.cookie(BrowserSession.SESSION_COOKIE).orElseThrow();
    String csrf = person.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();
    return Map.of(
        "Cookie",
        BrowserSession.SESSION_COOKIE
            + "="
            + session
            + "; "
            + BrowserSession.CSRF_COOKIE
            + "="
            + csrf,
        BrowserSession.CSRF_HEADER,
        csrf,
        "Content-Type",
        "application/json");
  }

  private static Map<String, String> withKey(Map<String, String> credentials, UUID key) {
    Map<String, String> headers = new HashMap<>(credentials);
    headers.put("Idempotency-Key", key.toString());
    return headers;
  }
}
