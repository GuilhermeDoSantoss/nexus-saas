package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.MutableClock;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/**
 * As páginas da interface e os arquivos que elas carregam, por requisições HTTP de verdade ({@code
 * WEB-01}).
 *
 * <p>É a única superfície pública da aplicação além das sondas de saúde, então a suíte prova os
 * dois lados dela: o que um visitante recebe (o documento, o tipo, a regra de cache, a política de
 * segurança de conteúdo dos documentos) e o que continua fechado (todo endereço fora do catálogo,
 * todo método que não seja {@code GET} ou {@code HEAD}, toda tentativa de sair do diretório dos
 * arquivos, e qualquer efeito sobre uma sessão).
 *
 * <p>Os documentos vêm de uma fixture ({@code src/test/resources/web-fixture}); o que as páginas de
 * verdade contêm é provado em um navegador pelas suítes do frontend.
 */
@IntegrationTest
class StaticPageDeliveryIntegrationTest {

  private static final String SCRIPT = "/assets/fixture-app.js";
  private static final String STYLE_SHEET = "/assets/fixture-style.css";
  private static final String API_POLICY =
      "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

  private final int port;
  private final HttpProbe http;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();
  @Autowired private MutableClock clock;

  @Value("${server.compression.mime-types}")
  private List<String> compressedTypes;

  StaticPageDeliveryIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
    this.http = new HttpProbe(port);
  }

  @AfterEach
  void backToTheRealTime() {
    clock.reset();
  }

  // --------------------------------------------------------------------- o que um visitante recebe

  /**
   * Toda página do catálogo é respondida a um visitante sem sessão, como um documento HTML que o
   * navegador precisa revalidar antes de reutilizar, e sem criar estado algum no servidor.
   */
  @ParameterizedTest
  @EnumSource(StaticPage.class)
  void everyPageOfTheCatalogIsServedToAnAnonymousVisitor(StaticPage page) {
    HttpResponse<String> response = http.get(page.path());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.body()).startsWith("<!doctype html>").contains("page fixture");
    assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-cache");
    assertThat(response.headers().firstValue("ETag"))
        .hasValueSatisfying(tag -> assertThat(tag).matches("\"[0-9a-f]{32}\""));
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /** As páginas são documentos diferentes: o endereço decide qual é respondido. */
  @Test
  void eachAddressAnswersItsOwnDocument() {
    assertThat(http.get(StaticPage.ENTRY.path()).body()).contains("Entry page fixture");
    assertThat(http.get(StaticPage.HOME.path()).body()).contains("Home page fixture");
    assertThat(http.get(StaticPage.ORGANIZATIONS.path()).body())
        .contains("Organizations page fixture");
    assertThat(http.get(StaticPage.NEW_ORGANIZATION.path()).body())
        .contains("New organization page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_OVERVIEW.path()).body())
        .contains("Overview page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_PROJECTS.path()).body())
        .contains("Projects page fixture");
    assertThat(http.get(StaticPage.PROJECT.path()).body()).contains("Project page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_MEMBERS.path()).body())
        .contains("Members page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_PLAN.path()).body()).contains("Plan page fixture");
    assertThat(http.get(StaticPage.CHECKOUT.path()).body()).contains("Checkout page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_AUDIT.path()).body())
        .contains("Audit page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_SETTINGS.path()).body())
        .contains("Settings page fixture");
    assertThat(http.get(StaticPage.INVITATION.path()).body()).contains("Invitation page fixture");
  }

  /**
   * A consulta do endereço não seleciona nada no servidor: a página de uma organização é o mesmo
   * documento, com a mesma etiqueta de entidade, seja qual for o identificador no endereço, até um
   * que não é identificador. Qual organização é mostrada é decidido depois, pela API do navegador,
   * contra a membership da pessoa autenticada; o documento não tem dado a vazar.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/overview?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/overview?organization=00000000-0000-4000-8000-000000000000",
        "/overview?organization=..%2F..%2Factuator%2Fenv",
        "/overview?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&organization=other",
        "/overview?unknown=1",
        "/projects?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/projects?organization=..%2F..%2Factuator%2Fenv",
        "/project?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d"
            + "&project=5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/project?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&project=..%2F..%2Factuator",
        "/project?project=5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/members?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/members?organization=00000000-0000-4000-8000-000000000000",
        "/members?organization=..%2F..%2Factuator%2Fenv",
        "/members?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&status=REVOKED",
        "/plan?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/plan?organization=..%2F..%2Factuator%2Fenv",
        "/plan?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&plan=PRO",
        "/checkout?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/checkout?organization=..%2F..%2Factuator%2Fenv",
        "/checkout?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&method=PIX",
        "/audit?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/audit?organization=..%2F..%2Factuator%2Fenv",
        "/audit?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d"
            + "&type=project&action=project.archived&from=2026-12-01&to=2026-12-31",
        "/settings?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/settings?organization=..%2F..%2Factuator%2Fenv",
        "/settings?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&name=other"
      })
  void theQueryStringOfAPageDoesNotChangeWhatIsServed(String address) {
    HttpResponse<String> plain = http.get(address.substring(0, address.indexOf('?')));

    HttpResponse<String> withQuery = http.get(address);

    assertThat(withQuery.statusCode()).isEqualTo(200);
    assertThat(withQuery.body()).isEqualTo(plain.body());
    assertThat(withQuery.headers().firstValue("ETag"))
        .isEqualTo(plain.headers().firstValue("ETag"));
    assertThat(withQuery.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * Páginas e arquivos levam a política de segurança de conteúdo dos documentos e os outros
   * cabeçalhos de segurança, no sucesso e na recusa: um arquivo que não existe é respondido pela
   * mesma cadeia. A página de contratação também: o provedor desta suíte não pede cartão, e por
   * isso nenhum script de fora é permitido nela.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/",
        "/home",
        "/organizations",
        "/new-organization",
        "/overview",
        "/projects",
        "/project",
        "/members",
        "/plan",
        "/checkout",
        "/audit",
        "/settings",
        "/invitation",
        SCRIPT,
        STYLE_SHEET,
        "/assets/not-in-the-build.js"
      })
  void pagesAndTheirFilesCarryThePolicyOfDocuments(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.headers().firstValue("Content-Security-Policy"))
        .hasValue(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.headers().firstValue("X-Frame-Options")).hasValue("DENY");
    assertThat(response.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.headers().firstValue("Cross-Origin-Resource-Policy"))
        .hasValue("same-origin");
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /** Um navegador que já tem a página atual recebe um 304 vazio no lugar do documento. */
  @ParameterizedTest
  @EnumSource(StaticPage.class)
  void aPageIsRevalidatedByItsEntityTag(StaticPage page) {
    String entityTag = http.get(page.path()).headers().firstValue("ETag").orElseThrow();

    HttpResponse<String> current =
        http.exchange("GET", page.path(), Map.of("If-None-Match", entityTag), null);
    HttpResponse<String> stale =
        http.exchange("GET", page.path(), Map.of("If-None-Match", "\"another-build\""), null);

    assertThat(current.statusCode()).isEqualTo(304);
    assertThat(current.body()).isEmpty();
    assertThat(current.headers().firstValue("ETag")).hasValue(entityTag);
    assertThat(current.headers().firstValue("Cache-Control")).hasValue("no-cache");
    assertThat(current.headers().firstValue("Content-Security-Policy"))
        .hasValue(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(stale.statusCode()).isEqualTo(200);
    assertThat(stale.body()).contains("page fixture");
  }

  @Test
  void headAnswersTheHeadersOfAPageWithoutTheDocument() {
    HttpResponse<String> response = http.exchange("HEAD", "/home", Map.of(), null);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEmpty();
    assertThat(response.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
    assertThat(response.headers().firstValue("ETag")).isPresent();
  }

  /**
   * Os arquivos de uma página são servidos com o tipo que o navegador exige sob {@code nosniff}
   * (ele recusa um script ou uma folha de estilo com outro tipo) e podem ser guardados por um ano:
   * o build dá a cada arquivo um nome tirado do conteúdo, então o mesmo nome é sempre o mesmo
   * arquivo.
   */
  @ParameterizedTest
  @CsvSource({
    SCRIPT + ",text/javascript,nexus-web-fixture",
    STYLE_SHEET + ",text/css,.fixture-rule-40"
  })
  void theFilesOfAPageAreServedWithTheirTypeAndCachedAsImmutable(
      String path, String type, String endOfTheFile) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith(type));
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValue("max-age=31536000, public, immutable");
    // Só revelaria a data em que a imagem foi construída; nada revalida um arquivo imutável.
    assertThat(response.headers().firstValue("Last-Modified")).isEmpty();
    // Um trecho do fim de cada arquivo: o corpo chegou inteiro.
    assertThat(response.body()).contains(endOfTheFile);
  }

  /**
   * Uma folha de estilo ou um script viaja comprimido para um navegador que aceita, e como é para
   * um cliente que não pede. {@code Vary} diz a qualquer cache no caminho que os dois diferem.
   */
  @Test
  void textFilesAreCompressedOnlyForClientsThatAcceptIt() {
    HttpResponse<String> compressed =
        http.exchange("GET", STYLE_SHEET, Map.of("Accept-Encoding", "gzip"), null);
    HttpResponse<String> plain = http.get(STYLE_SHEET);

    assertThat(compressed.statusCode()).isEqualTo(200);
    assertThat(compressed.headers().firstValue("Content-Encoding")).hasValue("gzip");
    assertThat(compressed.headers().firstValue("Vary").orElse("").toLowerCase(Locale.ROOT))
        .contains("accept-encoding");
    assertThat(compressed.headers().firstValue("Cache-Control"))
        .hasValue("max-age=31536000, public, immutable");
    assertThat(plain.headers().firstValue("Content-Encoding")).isEmpty();
    assertThat(plain.body()).contains(".fixture-rule-40");
  }

  /**
   * A compressão é uma lista dos tipos de texto da interface e nada mais. Nenhum tipo JSON está
   * nela: uma resposta da API nunca é comprimida, então o tamanho de um corpo comprimido não pode
   * revelar o que ele traz. Um tipo acrescentado aqui tem de ser defendido em revisão.
   */
  @Test
  void compressionIsLimitedToTheTextFilesOfTheInterface() {
    assertThat(compressedTypes).containsExactly("text/css", "text/javascript", "image/svg+xml");

    HttpResponse<String> problem =
        http.exchange(
            "GET", "/app/api/v1/organizations", Map.of("Accept-Encoding", "gzip, br"), null);
    assertThat(problem.headers().firstValue("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
    assertThat(problem.headers().firstValue("Content-Encoding")).isEmpty();
  }

  /**
   * Um arquivo que não está no build é um 404 do contrato de erros, nunca guardado: depois da
   * próxima implantação o mesmo nome pode existir.
   */
  @ParameterizedTest
  @ValueSource(strings = {"/assets/not-in-the-build.js", "/assets/", "/assets"})
  void aFileThatIsNotInTheBuildIsNotFoundAndNeverStored(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("request.route_not_found");
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValueSatisfying(cacheControl -> assertThat(cacheControl).contains("no-store"));
  }

  // ------------------------------------------------------------------------ o que continua fechado

  /**
   * Só os endereços do catálogo são páginas. Nomes de arquivo do build, uma barra no fim, um
   * documento que está no build mas não no catálogo, o guia de estilo, que só existe no
   * desenvolvimento, e todo o resto são negados pela última cadeia exatamente como qualquer rota
   * desconhecida: a resposta nem revela quais arquivos existem.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/index.html",
        "/home.html",
        "/home/",
        "/Home",
        "/organizations.html",
        "/organizations/",
        "/organizations/new",
        "/organization",
        "/overview/7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d",
        "/projects.html",
        "/projects/",
        "/projects/5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/project.html",
        "/project/",
        "/project/5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/Projects",
        "/members.html",
        "/members/",
        "/members/5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/member",
        "/plan.html",
        "/plan/",
        "/plan/PRO",
        "/plans",
        "/checkout.html",
        "/checkout/",
        "/checkout/5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/audit.html",
        "/audit/",
        "/audit/5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60",
        "/audits",
        "/settings.html",
        "/settings/",
        "/settings/name",
        "/setting",
        "/new-organization.html",
        "/invitation/accept",
        "/invitations",
        "/unlisted.html",
        "/unlisted",
        "/styleguide",
        "/styleguide.html",
        "/README.md",
        "/favicon.ico",
        "/asset/fixture-app.js",
        "/web-fixture/index.html"
      })
  void addressesOutsideTheCatalogAreDeniedLikeAnyUnknownRoute(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Content-Security-Policy")).hasValue(API_POLICY);
    assertThat(response.body()).doesNotContain("page fixture").doesNotContain("Stands in for");
  }

  /**
   * A superfície pública é só de leitura: qualquer outro método em uma página ou em um arquivo
   * nunca entra na cadeia das páginas e é negado pela última, sem criar sessão.
   */
  @ParameterizedTest
  @CsvSource({
    "POST,/",
    "PUT,/",
    "PATCH,/",
    "DELETE,/",
    "OPTIONS,/",
    "POST,/home",
    "DELETE,/home",
    "OPTIONS,/home",
    "POST," + SCRIPT,
    "PUT," + SCRIPT,
    "DELETE," + SCRIPT,
    "OPTIONS," + SCRIPT
  })
  void anyMethodOtherThanGetAndHeadIsDenied(String method, String path) {
    HttpResponse<String> response = http.exchange(method, path, Map.of(), null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.headers().firstValue("Content-Security-Policy")).hasValue(API_POLICY);
    assertThat(response.headers().allValues("Set-Cookie")).isEmpty();
  }

  /**
   * Sair do diretório dos arquivos. {@code unlisted.html} está um nível acima dele no build e não
   * está no catálogo; nenhuma forma de escrever "um nível acima" chega a ele. As requisições são
   * escritas no socket como são, porque um cliente HTTP normalizaria o caminho antes de enviá-lo.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/assets/../unlisted.html",
        "/assets/%2e%2e/unlisted.html",
        "/assets/..%2funlisted.html",
        "/assets/..%5cunlisted.html",
        "/assets/..;/unlisted.html",
        "/assets/%252e%252e/unlisted.html",
        "/assets//../unlisted.html"
      })
  void noPathLeavesTheAssetsDirectory(String target) {
    String answer =
        http.sendRaw("GET " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");

    assertThat(answer).startsWith("HTTP/1.1 400");
    assertThat(answer).doesNotContain("Unlisted page fixture").doesNotContain("never served");
  }

  // ----------------------------------------------------------------------------- páginas e sessões

  /** Um login bem-sucedido chega a uma página do catálogo, que o navegador autenticado recebe. */
  @Test
  void theLandingAfterSignInIsThePageTheApplicationServes() {
    BrowserSession browser = new BrowserSession(port);

    HttpResponse<String> callback =
        browser.signIn(identityProvider, "landing-" + UUID.randomUUID());

    assertThat(callback.statusCode()).isEqualTo(302);
    assertThat(BrowserSession.location(callback).getPath()).isEqualTo(StaticPage.HOME.path());
    HttpResponse<String> landing = browser.get(BrowserSession.location(callback).getPath());
    assertThat(landing.statusCode()).isEqualTo(200);
    assertThat(landing.body()).contains("Home page fixture");
  }

  /**
   * A cadeia das páginas ignora o cookie de sessão que o navegador envia junto: pedir uma página
   * não conta como atividade. Vinte e nove minutos parado, uma página aberta, mais dois minutos: a
   * sessão acabou no limite de trinta minutos como se a página nunca tivesse sido pedida. Só
   * requisições à API do navegador, que passam pelas regras de sessão, mantêm uma sessão viva.
   */
  @Test
  void aPageRequestDoesNotRenewASession() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "page-view-" + UUID.randomUUID());
    assertThat(browser.get(BrowserSession.SESSION_PATH).statusCode()).isEqualTo(200);

    clock.advance(Duration.ofMinutes(29));
    HttpResponse<String> page = browser.get(StaticPage.HOME.path());
    clock.advance(Duration.ofMinutes(2));
    HttpResponse<String> session = browser.get(BrowserSession.SESSION_PATH);

    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(page.headers().allValues("Set-Cookie")).isEmpty();
    assertThat(session.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(session).code()).isEqualTo("auth.session_expired");
  }

  /**
   * A página é o mesmo documento com ou sem sessão: não traz dado da pessoa autenticada, e é isso
   * que torna seguro servi-la a qualquer um.
   */
  @Test
  void aPageIsTheSameDocumentForASignedInPersonAndForAVisitor() {
    BrowserSession browser = new BrowserSession(port);
    browser.signIn(identityProvider, "same-document-" + UUID.randomUUID());

    HttpResponse<String> signedIn = browser.get(StaticPage.HOME.path());
    HttpResponse<String> anonymous = http.get(StaticPage.HOME.path());

    assertThat(signedIn.body()).isEqualTo(anonymous.body());
    assertThat(signedIn.headers().firstValue("ETag"))
        .isEqualTo(anonymous.headers().firstValue("ETag"));
  }
}
