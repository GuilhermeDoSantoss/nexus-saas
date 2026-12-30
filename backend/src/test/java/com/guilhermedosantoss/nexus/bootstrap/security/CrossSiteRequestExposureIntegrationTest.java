package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import jakarta.servlet.http.HttpServletRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;

/**
 * Evidência por trás de desligar a proteção de CSRF nas cadeias sem estado (alerta do CodeQL
 * "Disabled Spring CSRF protection", {@code EXT-07}), e prova de que a única cadeia com sessão de
 * navegador a exige ({@code IAM-02}).
 *
 * <p>Uma falsificação entre sites precisa de uma credencial que o navegador da vítima anexe
 * sozinho: um cookie, credenciais HTTP Basic ou Negotiate em cache, ou um certificado de cliente. A
 * requisição forjada também só pode usar o que uma página consegue enviar sem um preflight de CORS:
 * um formulário ou uma requisição simples, nunca um cabeçalho {@code Authorization}. Estes testes
 * enviam cada um desses ingredientes a cada cadeia e mostram que nenhum autentica ninguém, e que
 * nenhuma resposta cria um cookie de que uma falsificação posterior pudesse se aproveitar.
 *
 * <p>A cadeia do navegador autentica com um cookie de sessão, o ingrediente de que uma falsificação
 * precisa, então exige um token de CSRF em toda requisição de alteração; os testes abaixo forjam
 * requisições contra uma sessão autenticada de verdade e mostram que elas são recusadas e deixam a
 * sessão intacta.
 *
 * <p>O teste {@code everyChainThatAcceptsBrowserCredentialsHasCsrfProtection} é uma armadilha: uma
 * cadeia que autentica pelo navegador (formulário, login OAuth2, Basic, remember-me, certificado de
 * cliente) tem de ter proteção de CSRF, ou o build falha. Foi escrito antes de a cadeia do
 * navegador existir e hoje também prova que ela a tem.
 */
@IntegrationTest
class CrossSiteRequestExposureIntegrationTest {

  private static final String API_ROUTE = "/api/v1/cross-site-probe";
  private static final String FORM = "application/x-www-form-urlencoded";

  /**
   * Cookies que um navegador pode ter para este host. No ambiente local o Keycloak roda no mesmo
   * host, em outra porta, e cookies não são isolados por porta, então os cookies de sessão dele
   * também chegam à API.
   */
  private static final String AMBIENT_COOKIES =
      "JSESSIONID=forged-session; SESSION=forged; KEYCLOAK_SESSION=nexus/abc; AUTH_SESSION_ID=xyz";

  private final HttpProbe http;
  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  @Autowired private List<SecurityFilterChain> chains;

  CrossSiteRequestExposureIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
    this.port = port;
  }

  /**
   * Um caminho por cadeia sem estado que protege alguma coisa: API de integração, operação,
   * notificações do provedor de pagamento (PAY-05) e a que nega tudo. A cadeia das páginas fica de
   * fora porque não tem para que autenticar: serve o mesmo documento público a todos e não aceita
   * método de alteração ({@code StaticPageDeliveryIntegrationTest}).
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        API_ROUTE,
        "/actuator/health",
        "/webhooks/payments/pagbank",
        "/console/organizations"
      })
  void browserAttachedCredentialsAuthenticateNobody(String path) {
    for (Map<String, String> ambient :
        List.of(
            Map.of("Cookie", AMBIENT_COOKIES),
            Map.of("Authorization", "Basic dXNlcjpwYXNzd29yZA=="),
            Map.of("Authorization", "Negotiate YIIBhwYGKwYBBQUCoIIBezCCAXegDTAL"))) {
      HttpResponse<String> response =
          http.exchange("POST", path, withFormHeaders(ambient), "name=forged");

      assertThat(response.statusCode()).as("%s with %s", path, ambient.keySet()).isEqualTo(401);
      assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
      assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
    }
  }

  /**
   * Um formulário HTML é a única forma de uma página de outro site enviar um token sem preflight. O
   * token só é lido do cabeçalho {@code Authorization}, então nem um token válido no corpo do
   * formulário ou na query string autentica alguém.
   */
  @Test
  void aValidTokenOutsideTheAuthorizationHeaderIsIgnored() {
    String token = identityProvider.validToken();

    HttpResponse<String> inForm =
        http.exchange("POST", API_ROUTE, Map.of("Content-Type", FORM), "access_token=" + token);
    HttpResponse<String> inQuery = http.get(API_ROUTE + "?access_token=" + token);

    assertThat(inForm.statusCode()).isEqualTo(401);
    assertThat(inQuery.statusCode()).isEqualTo(401);
  }

  /**
   * O script de outro site só conseguiria enviar o cabeçalho depois de um preflight de CORS
   * concedido. Nenhuma origem é autorizada, então o navegador nunca envia a requisição de verdade.
   */
  @Test
  void aCrossOriginPreflightIsNotGranted() {
    HttpResponse<String> response =
        http.exchange(
            "OPTIONS",
            API_ROUTE,
            Map.of(
                "Origin", "https://attacker.example",
                "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "authorization,content-type"),
            null);

    assertThat(response.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    assertThat(response.headers().firstValue("Access-Control-Allow-Credentials")).isEmpty();
  }

  /**
   * Uma requisição com Bearer bem-sucedida não pode deixar uma sessão para trás: um cookie de
   * sessão é exatamente a credencial que uma requisição forjada depois usaria. Um cookie de sessão
   * forjado enviado junto é ignorado, porque só o token decide.
   */
  @Test
  void anAuthenticatedRequestCreatesNoSession() {
    HttpResponse<String> response =
        http.exchange(
            "GET",
            API_ROUTE,
            Map.of(
                "Authorization",
                "Bearer " + identityProvider.validToken(),
                "Cookie",
                AMBIENT_COOKIES),
            null);

    assertThat(response.statusCode()).as("token accepted, no operation declared").isEqualTo(403);
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * A cadeia do navegador com credenciais ambientes forjadas e sem token de CSRF: recusada pela
   * conferência de CSRF antes de qualquer outra coisa, e nenhuma sessão é criada para quem forjou.
   */
  @Test
  void aForgedStateChangingRequestToTheBrowserSurfaceIsRefusedWithoutCreatingASession() {
    HttpResponse<String> response =
        http.exchange(
            "POST",
            BrowserSession.LOGOUT_PATH,
            withFormHeaders(Map.of("Cookie", AMBIENT_COOKIES)),
            "name=forged");

    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.csrf_rejected");
    assertThat(BrowserSession.setCookieHeader(response, BrowserSession.SESSION_COOKIE)).isEmpty();
  }

  /**
   * O caso para o qual a proteção de CSRF existe: uma pessoa está autenticada, e outro site faz o
   * navegador dela enviar uma alteração com o cookie de sessão verdadeiro. Sem o token a requisição
   * é recusada, e a sessão continua autenticada depois (o logout forjado não aconteceu). Um token
   * de outra sessão também não serve.
   */
  @Test
  void aSignedInSessionCannotBeRiddenByAForgedRequest() {
    BrowserSession victim = new BrowserSession(port);
    victim.signIn(identityProvider, "csrf-victim-" + UUID.randomUUID());
    BrowserSession attacker = new BrowserSession(port);
    attacker.get(BrowserSession.SESSION_PATH);
    String attackersToken = attacker.cookie(BrowserSession.CSRF_COOKIE).orElseThrow();

    HttpResponse<String> withoutToken =
        victim.send(
            "POST", BrowserSession.LOGOUT_PATH, Map.of("Origin", "https://attacker.example"));
    HttpResponse<String> withAnotherSessionsToken =
        victim.send(
            "POST", BrowserSession.LOGOUT_PATH, Map.of(BrowserSession.CSRF_HEADER, attackersToken));

    assertThat(withoutToken.statusCode()).isEqualTo(403);
    assertThat(ProblemDocument.of(withoutToken).code()).isEqualTo("auth.csrf_rejected");
    assertThat(withAnotherSessionsToken.statusCode()).isEqualTo(403);
    assertThat(victim.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);
  }

  /**
   * Armadilha: uma cadeia que autentica pelo navegador tem de ter proteção de CSRF. Exatamente uma
   * faz isso (a do navegador, com o login OIDC), e ela a tem; as cinco cadeias sem estado
   * (operação, API de integração, páginas da interface, notificações do provedor de pagamento e a
   * que nega tudo) não aceitam credencial de navegador. A contagem faz parte da armadilha: uma
   * sétima cadeia tem de ser revista aqui.
   */
  @Test
  void everyChainThatAcceptsBrowserCredentialsHasCsrfProtection() {
    assertThat(chains).hasSize(6);
    for (SecurityFilterChain chain : chains) {
      assertThat(BrowserCredentialFilters.violations(chain.getFilters()))
          .as("browser credential filters without CSRF protection in %s", chain)
          .isEmpty();
    }
    assertThat(chains)
        .filteredOn(chain ->
            chain.getFilters().stream().anyMatch(OAuth2LoginAuthenticationFilter.class::isInstance))
        .singleElement()
        .satisfies(
            browser -> assertThat(browser.getFilters()).anyMatch(CsrfFilter.class::isInstance));
  }

  /**
   * A única operação que o servidor do provedor de pagamento chama é também a única dispensada da
   * conferência de CSRF na cadeia dela. Duas partes, porque uma sem a outra não bastaria:
   *
   * <ul>
   *   <li>a cadeia só atende essa operação. Todo o resto abaixo de {@code /webhooks} é negado pela
   *       última cadeia, onde uma requisição anônima não cria sessão;
   *   <li>o filtro continua na cadeia, com essa exceção e nenhuma outra. O teste entrega a ele
   *       requisições que hoje não chegam lá: é o que aconteceria com uma rota acrescentada à
   *       cadeia por engano, e ela nasceria protegida.
   * </ul>
   */
  @ParameterizedTest
  @CsvSource({
    "PUT,    /webhooks/payments/pagbank",
    "PATCH,  /webhooks/payments/pagbank",
    "DELETE, /webhooks/payments/pagbank",
    "POST,   /webhooks/payments/pagbank/other",
    "POST,   /webhooks/payments/another-provider",
    "POST,   /webhooks",
    "POST,   /app/api/v1/organizations"
  })
  void onlyTheNotificationOfTheProviderIsExemptFromTheCsrfCheck(String method, String path)
      throws Exception {
    MockHttpServletRequest notification =
        new MockHttpServletRequest("POST", "/webhooks/payments/pagbank");
    MockHttpServletRequest neighbour = new MockHttpServletRequest(method, path);

    SecurityFilterChain chain = chainOf(notification);
    assertThat(chain.matches(neighbour)).as("%s %s on the same chain", method, path).isFalse();

    MockFilterChain afterTheNotification = new MockFilterChain();
    csrfCheckOf(chain).doFilter(notification, new MockHttpServletResponse(), afterTheNotification);
    assertThat(afterTheNotification.getRequest()).as("the notification goes on").isNotNull();
    assertThat(notification.getSession(false)).as("and creates no session").isNull();

    MockHttpServletResponse refusal = new MockHttpServletResponse();
    MockFilterChain afterTheNeighbour = new MockFilterChain();
    csrfCheckOf(chain).doFilter(neighbour, refusal, afterTheNeighbour);
    assertThat(refusal.getStatus()).as("%s %s without a token", method, path).isEqualTo(403);
    assertThat(afterTheNeighbour.getRequest()).as("the neighbour stops there").isNull();
  }

  /** A cadeia que atende a requisição: a primeira, na ordem em que o framework as consulta. */
  private SecurityFilterChain chainOf(HttpServletRequest request) {
    return chains.stream().filter(chain -> chain.matches(request)).findFirst().orElseThrow();
  }

  private static CsrfFilter csrfCheckOf(SecurityFilterChain chain) {
    return chain.getFilters().stream()
        .filter(CsrfFilter.class::isInstance)
        .map(CsrfFilter.class::cast)
        .findFirst()
        .orElseThrow(() -> new AssertionError("the chain has no CSRF check: " + chain));
  }

  private static Map<String, String> withFormHeaders(Map<String, String> ambient) {
    Map<String, String> headers = new HashMap<>(ambient);
    headers.put("Content-Type", FORM);
    headers.put("Origin", "https://attacker.example");
    return headers;
  }
}
