package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * As mesmas recusas, pedidas por uma pessoa num navegador e por um programa, por HTTP real ({@code
 * WEB-10}).
 *
 * <p>Duas coisas são provadas juntas de propósito. Uma pessoa recebe uma página que consegue ler,
 * com os estilos permitidos pela política de segurança de conteúdo das páginas e nunca guardada; e
 * nada mais na recusa muda: o status, os cookies, a métrica e o documento que um programa recebe
 * são os que as suítes de segurança já fixam. Os documentos vêm do exemplo de teste; o que os de
 * verdade dizem é provado num navegador pelas suítes da interface.
 */
@IntegrationTest
class ErrorPageNegotiationIntegrationTest {

  /** O que o Chromium envia quando uma pessoa abre um endereço. */
  private static final Map<String, String> BROWSER =
      Map.of(
          "Accept",
          "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");

  private static final String NOT_FOUND = "Not found error fixture";
  private static final String SIGN_IN_FAILED = "Sign-in failed error fixture";

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MutableClock clock;
  @Autowired private MeterRegistry meters;

  ErrorPageNegotiationIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @AfterEach
  void backToTheRealTime() {
    clock.reset();
  }

  // ------------------------------------------------------- um endereço que não leva a lugar nenhum

  /** A recusa da última cadeia e o 404 de um arquivo que não está no build. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/organizacoes",
        "/home/",
        "/not-found.html",
        "/unavailable.html",
        "/error",
        "/app-other",
        "/assets/not-in-the-build.js"
      })
  void anAddressThatLeadsNowhereIsAPageForAPersonAndAProblemForAProgram(String path) {
    HttpResponse<String> program = http.get(path);

    HttpResponse<String> person = http.exchange("GET", path, BROWSER, null);

    assertThat(ProblemDocument.of(program).code()).isNotBlank();
    assertThat(person.statusCode()).isEqualTo(program.statusCode()).isBetween(400, 499);
    assertThat(person.body()).contains(NOT_FOUND);
    assertIsAPageOfARefusal(person);
  }

  /**
   * A página não diz nada sobre o que foi pedido. O endereço é a única entrada de uma rota
   * desconhecida, então repeti-lo seria o jeito de pôr o texto, ou a marcação, de outra pessoa sob
   * esta origem.
   */
  @Test
  void thePageNeverRepeatsTheAddress() {
    HttpResponse<String> person =
        http.exchange(
            "GET", "/marcador-do-caminho?q=marcador-da-consulta%3Cscript%3E", BROWSER, null);

    assertThat(person.body())
        .contains(NOT_FOUND)
        .doesNotContain("marcador-do-caminho")
        .doesNotContain("marcador-da-consulta")
        .doesNotContain("<script");
  }

  /**
   * Recusada pelo firewall HTTP antes de qualquer cadeia de segurança rodar: esta resposta é
   * escrita durante o despacho ERROR do contêiner, o outro dos dois jeitos de um erro ser montado.
   */
  @Test
  void anAddressRefusedByTheFirewallIsAPageToo() {
    HttpResponse<String> program = http.get("/home;jsessionid=1");

    HttpResponse<String> person = http.exchange("GET", "/home;jsessionid=1", BROWSER, null);

    assertThat(ProblemDocument.of(program).code()).isEqualTo("request.rejected");
    assertThat(person.statusCode()).isEqualTo(400);
    assertThat(person.body()).contains(NOT_FOUND);
    assertIsAPageOfARefusal(person);
  }

  @Test
  void headAnswersTheHeadersOfThePageWithoutTheDocument() {
    HttpResponse<String> response = http.exchange("HEAD", "/organizacoes", BROWSER, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.body()).isEmpty();
  }

  /**
   * Contada e respondida como qualquer outra recusa: o formato não é um caminho em volta das
   * métricas.
   */
  @Test
  void aRefusalAnsweredWithAPageIsCountedLikeAnyOther() {
    double before = refusalsWithoutCredential();

    http.exchange("GET", "/organizacoes", BROWSER, null);

    assertThat(refusalsWithoutCredential()).isEqualTo(before + 1);
  }

  // --------------------------------------------------------------- o que continua respondendo JSON

  /** As APIs e os endpoints operacionais publicam um formato de erro só, e o mantêm. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/app/api/v1/session",
        "/app/api/v1/organizations",
        "/app/unknown",
        "/api/v1/organizations/7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d/projects",
        "/api/v2/unknown",
        "/api",
        "/actuator",
        "/actuator/env"
      })
  void theApisAnswerTheProblemEvenToABrowser(String path) {
    HttpResponse<String> response = http.exchange("GET", path, BROWSER, null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(ApiResponseHeaders.CONTENT_SECURITY_POLICY);
  }

  /**
   * Só abrir um endereço é uma navegação. Uma mudança é respondida com um problema, tenha sido uma
   * cadeia a recusá-la ou o firewall HTTP, antes de qualquer cadeia: nesse caso o contêiner monta o
   * erro num segundo despacho, que apresenta toda requisição como um {@code GET}.
   */
  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
  void aChangeIsNeverAnsweredWithAPage(String method) {
    HttpResponse<String> byAChain = http.exchange(method, "/organizacoes", BROWSER, null);
    HttpResponse<String> byTheFirewall = http.exchange(method, "/home;a=b", BROWSER, null);

    assertThat(byAChain.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(byAChain).code()).isEqualTo("auth.authentication_required");
    assertThat(byTheFirewall.statusCode()).isEqualTo(400);
    assertThat(ProblemDocument.of(byTheFirewall).code()).isEqualTo("request.rejected");
  }

  // --------------------------------------------------------------------------------------- entrada

  /**
   * Uma volta do provedor de identidade que não pode ser aceita. Diz-se à pessoa para começar de
   * novo, o motivo continua sem ser publicado, o que o endereço levava não é repetido e não existe
   * sessão autenticada: exatamente o que se responde a um programa, em outro formato.
   */
  @Test
  void aSignInThatFailedIsAPageThatOffersANewOne() {
    BrowserSession browser = new BrowserSession(port);
    browser.startLogin();

    HttpResponse<String> callback =
        browser.send(
            "GET",
            BrowserSession.CALLBACK_PATH
                + "?error=access_denied&error_description=texto-de-terceiros&state=forged",
            BROWSER);

    assertThat(callback.statusCode()).isEqualTo(401);
    assertThat(callback.body()).contains(SIGN_IN_FAILED).doesNotContain("texto-de-terceiros");
    assertIsAPageOfARefusal(callback);
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(401);
  }

  /**
   * Uma sessão que chegou ao limite, percebida quando a pessoa pede para entrar. A recusa a encerra
   * no servidor e descarta o cookie, como faz para um programa, então a entrada que a página
   * oferece começa limpa, em vez de ser recusada pelo mesmo motivo.
   */
  @Test
  void aSessionThatEndedIsAPageThatOffersANewSignIn() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "ended-" + UUID.randomUUID());
    clock.advance(Duration.ofMinutes(31));

    HttpResponse<String> refused = browser.send("GET", BrowserSession.LOGIN_PATH, BROWSER);
    Optional<String> sessionLeft = browser.cookie(BrowserSession.SESSION_COOKIE);
    HttpResponse<String> again = browser.send("GET", BrowserSession.LOGIN_PATH, BROWSER);

    assertThat(refused.statusCode()).isEqualTo(401);
    assertThat(refused.body()).contains(SIGN_IN_FAILED);
    assertThat(sessionLeft).isEmpty();
    assertThat(again.statusCode()).isEqualTo(302);
  }

  // --------------------------------------------------------------------------------------- suporte

  /** O que a pessoa lê para o suporte é o que encontra a requisição no log. */
  @Test
  void theSupportCodeOfThePageIsTheCorrelationIdOfTheRequest() {
    HttpResponse<String> callback =
        http.exchange("GET", BrowserSession.CALLBACK_PATH + "?state=forged", BROWSER, null);

    String correlationId = callback.headers().firstValue("X-Correlation-Id").orElseThrow();
    assertThat(callback.body()).contains("<code>" + correlationId + "</code>").doesNotContain("{{");
  }

  /**
   * O único valor da requisição que chega ao documento é recusado quando não é um identificador.
   */
  @Test
  void aHostileCorrelationIdNeverReachesThePage() {
    HttpResponse<String> callback =
        http.exchange(
            "GET",
            BrowserSession.CALLBACK_PATH + "?state=forged",
            Map.of("Accept", "text/html", "X-Correlation-Id", "<img src=x onerror=alert(1)>"),
            null);

    // Nem como marcação nem como texto escapado: o valor é substituído, e não só tornado
    // inofensivo.
    assertThat(callback.body()).contains(SIGN_IN_FAILED).doesNotContain("onerror");
  }

  /**
   * Uma política, e a certa: duas seriam impostas juntas, e a das respostas JSON proíbe à página a
   * folha de estilos dela. Os outros cabeçalhos são os de toda resposta.
   */
  private static void assertIsAPageOfARefusal(HttpResponse<String> response) {
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.headers().allValues("Content-Security-Policy"))
        .containsExactly(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy"))
        .hasValue("same-origin");
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
    assertThat(response.headers().firstValue("ETag")).isEmpty();
    assertThat(response.headers().firstValue("X-Correlation-Id")).isPresent();
  }

  private double refusalsWithoutCredential() {
    return meters
        .counter("nexus.http.problems", "status", "401", "code", "auth.authentication_required")
        .count();
  }
}
