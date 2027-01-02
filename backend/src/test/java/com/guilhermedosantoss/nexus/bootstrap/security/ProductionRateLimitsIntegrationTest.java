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
 * Os limites que uma instalação realmente tem (SEC-02, ADR-019): este contexto roda com os valores
 * do {@code application.yaml} empacotado, lidos do arquivo e não repetidos aqui. Os outros testes
 * de integração tiram os limites do caminho, e {@link RateLimitHttpIntegrationTest} prova o
 * mecanismo com valores pequenos; nenhum dos dois perceberia um valor de produção mudado por
 * engano.
 *
 * <p>A criação de organização é o assunto porque é o limite mais estrito: 5 de uma vez, e depois
 * uma a cada 6 minutos. O tempo passa movendo o relógio da aplicação, sempre para a frente. Cada
 * teste usa pessoas próprias, então os testes não dividem um limite.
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

  /** Põe os valores empacotados de volta na frente dos que o profile de integração aumenta. */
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

  /**
   * Os valores aprovados. Mudar um é uma decisão de produto e de segurança, tomada aqui de
   * propósito.
   */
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
                new RateLimit(5, 20, Duration.ofHours(1)),
                new RateLimit(10, 40, Duration.ofHours(1))));
  }

  /**
   * Esgotamento, espera anunciada e recuperação: a sexta organização é recusada e não cria nada, a
   * pessoa continua usando o produto e, depois de exatamente a espera anunciada, a mesma requisição
   * (com a mesma chave de idempotência) é aceita, uma vez.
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
    // Uma vaga leva 360 s; o tempo real das seis requisições só encurta a espera.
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

  /** O que obtém um script que nunca para de tentar: a rajada e mais dez, 15 em uma hora. */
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

  /** Doze criações simultâneas da mesma pessoa: exatamente a rajada é aceita. */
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

  /** O limite esgotado de uma pessoa não custa nada a outra: a rajada inteira é dela. */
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
    // A requisição de chegada do login entrega ao navegador o cookie de CSRF.
    assertThat(session.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
    return session;
  }

  private static HttpResponse<String> create(BrowserSession person, UUID idempotencyKey) {
    // O corpo depende da chave, então repetir uma chave repete a mesma requisição.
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
