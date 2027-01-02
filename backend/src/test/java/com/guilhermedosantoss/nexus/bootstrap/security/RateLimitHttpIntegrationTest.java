package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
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
 * Limites de requisições por HTTP de verdade (SEC-02, ADR-019), com limites pequenos num contexto
 * próprio, para que cada um se esgote em poucas requisições.
 *
 * <p>Todo limite daqui se recompõe devagar (uma hora para a rajada inteira), então o teste controla
 * exatamente quando quem chama volta a ser atendido: movendo o relógio da aplicação. Antes de cada
 * teste o relógio avança duas horas, o que recompõe todos os baldes do contexto; ele nunca volta
 * nesta classe, porque um balde que já viu uma hora mais tarde ficaria esperando o relógio de
 * verdade alcançá-la.
 *
 * <p>Todas as requisições saem do endereço de loopback, então dividem o orçamento por endereço
 * (60); cada teste fica abaixo dele, menos o que o esgota de propósito.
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
      "nexus.rate-limit.payment-creation.per=1h",
      "nexus.rate-limit.card-authentication.burst=2",
      "nexus.rate-limit.card-authentication.requests=2",
      "nexus.rate-limit.card-authentication.per=1h"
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
   * Quem não se identifica é limitado por endereço. A recusa segue o contrato de erros, leva os
   * cabeçalhos de segurança e um {@code Retry-After} depois do qual quem chama volta a ser
   * atendido.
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
    // Uma ficha de 8 por hora leva 450 s; o tempo de verdade que passa durante o teste só a
    // encurta.
    assertThat(retryAfter).isBetween(440L, 450L);

    clock.advance(Duration.ofSeconds(retryAfter - 5));
    assertThat(http.get(LIVENESS).statusCode()).isEqualTo(429);
    clock.advance(Duration.ofSeconds(5));
    assertThat(http.get(LIVENESS).statusCode()).isEqualTo(200);
  }

  /**
   * A pessoa cujo endereço ficou sem requisições vê uma página, e não JSON, com o mesmo status e a
   * mesma espera. Ela leva uma única política de conteúdo, a que a deixa carregar os próprios
   * estilos.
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
   * Isolamento: a pessoa é limitada pela identidade, nunca pela organização. Alice gasta o
   * orçamento inteiro em requisições à organização de Bob, que ela não enxerga; o de Bob fica
   * intacto, e ele continua trabalhando na organização dele.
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

    // A requisição de chegada depois do login gastou uma das cinco fichas de Alice.
    assertThat(admitted).isEqualTo(4);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.rate_limited");
    // Bob gastou duas (a chegada e a criação da organização): restam três, todas atendidas.
    for (int i = 0; i < 3; i++) {
      assertThat(bob.get(ORGANIZATIONS + "/" + bobsOrganization).statusCode()).isEqualTo(200);
    }
    assertThat(bob.get(ORGANIZATIONS + "/" + bobsOrganization).statusCode()).isEqualTo(429);
  }

  /** Um service principal é limitado sozinho; outro não é afetado. */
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
   * Tokens forjados são cobrados do endereço de quem chama antes de a assinatura ser verificada,
   * então uma enxurrada deles vinda de um endereço para de custar verificações quando o orçamento
   * do endereço acaba.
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
   * Ver uma página são várias requisições (o documento e os arquivos que ele carrega), então as
   * páginas são cobradas só do endereço, nunca do orçamento anônimo, dimensionado para chamadas de
   * API: sessenta requisições de páginas e arquivos são atendidas onde a nona chamada anônima da
   * API é recusada. O orçamento do endereço ainda as contém, e a recusa leva a política dos
   * documentos e nunca é guardada pelo navegador no lugar da página.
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
   * Um fluxo sensível tem um orçamento próprio, mais apertado. A recusa dele não gasta o orçamento
   * geral da pessoa, que continua usando o resto do produto.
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
    // Das cinco fichas da pessoa, a chegada e as duas tentativas atendidas gastaram três; a recusa
    // não gastou nenhuma, então restam duas.
    for (int i = 0; i < 2; i++) {
      assertThat(carol.get(SESSION).statusCode()).isEqualTo(200);
    }
    assertThat(carol.get(SESSION).statusCode()).isEqualTo(429);
  }

  /**
   * As compras têm o orçamento de quem muda de ideia, e não o de um script: a terceira é recusada
   * antes de a aplicação pedir qualquer coisa ao provedor, e a página que acompanha uma cobrança
   * continua conseguindo lê-la.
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
    // A chegada, a organização e duas compras gastaram quatro das cinco fichas.
    assertThat(erin.get(ORGANIZATIONS + "/" + organization).statusCode()).isEqualTo(200);
  }

  /**
   * Abrir autenticações de cartão tem orçamento próprio: a terceira é recusada antes de se
   * perguntar se o meio é vendido, e a recusa não gasta o das compras nem o geral. Aqui o provedor
   * não autentica cartões, então as duas primeiras são atendidas com esse motivo.
   */
  @Test
  void cardAuthenticationsHaveTheirOwnStricterBudget() {
    BrowserSession frank = signedIn("rate-limit-frank-" + UUID.randomUUID());
    String organization = createOrganization(frank);

    assertThat(authentication(frank, organization).statusCode()).isEqualTo(422);
    assertThat(authentication(frank, organization).statusCode()).isEqualTo(422);
    HttpResponse<String> refused = authentication(frank, organization);

    assertThat(refused.statusCode()).isEqualTo(429);
    assertThat(refused.headers().firstValue("Retry-After")).isPresent();
    // A chegada, a organização e duas autenticações gastaram quatro das cinco fichas.
    assertThat(purchase(frank, organization).statusCode()).isEqualTo(201);
  }

  /**
   * Começar um login é limitado por endereço, e um começo recusado não cria sessão no servidor (o
   * limite é conferido antes de o filtro de login guardar o pedido de autorização).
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
   * Concorrência: 20 requisições simultâneas de uma pessoa com quatro fichas (uma rajada de 5, uma
   * gasta na chegada) atendem exatamente 4. O balde é atualizado com compare-and-set, então nenhuma
   * ficha é gasta duas vezes na disputa.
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
    // A requisição de chegada do login entrega ao navegador o cookie de CSRF.
    assertThat(session.get(SESSION).statusCode()).isEqualTo(200);
    return session;
  }

  /** O mesmo Pix em aberto todas as vezes, qualquer que seja a chave: o que se mede é o limite. */
  private static HttpResponse<String> purchase(BrowserSession owner, String organization) {
    return owner.send(
        "POST",
        ORGANIZATIONS + "/" + organization + "/payments",
        Map.of(
            BrowserSession.CSRF_HEADER,
            owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow(),
            "Idempotency-Key",
            UUID.randomUUID().toString()),
        SyntheticPayer.purchase("PIX"));
  }

  private static HttpResponse<String> authentication(BrowserSession owner, String organization) {
    return owner.send(
        "POST",
        ORGANIZATIONS + "/" + organization + "/card-authentications",
        Map.of(BrowserSession.CSRF_HEADER, owner.cookie(BrowserSession.CSRF_COOKIE).orElseThrow()),
        null);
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
