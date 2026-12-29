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
 * The pages of the interface and the files they load, through real HTTP requests ({@code WEB-01}).
 *
 * <p>This is the only public surface of the application besides the health probes, so the suite
 * proves both sides of it: what a visitor gets (the document, its type, its caching rule, the
 * content security policy of documents) and what stays closed (every address outside the catalog,
 * every method other than {@code GET} and {@code HEAD}, every attempt to leave the assets
 * directory, and any effect on a session).
 *
 * <p>The documents come from a fixture ({@code src/test/resources/web-fixture}); what the real
 * pages contain is proved in a browser by the frontend's suites.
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

  // ------------------------------------------------------------------ what a visitor gets

  /**
   * Every page of the catalog is answered to a visitor who has no session, as an HTML document the
   * browser must revalidate before reuse, and without creating any state on the server.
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

  /** The pages are different documents: the address decides which one is answered. */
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
    assertThat(http.get(StaticPage.ORGANIZATION_AUDIT.path()).body())
        .contains("Audit page fixture");
    assertThat(http.get(StaticPage.ORGANIZATION_SETTINGS.path()).body())
        .contains("Settings page fixture");
    assertThat(http.get(StaticPage.INVITATION.path()).body()).contains("Invitation page fixture");
  }

  /**
   * The query string selects nothing on the server: a page of an organization is the same document,
   * with the same entity tag, whatever identifier the address names, including one that is no
   * identifier at all. Which organization is shown is decided afterwards, by the browser API,
   * against the membership of the signed-in person; the document carries no data to leak.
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
   * Pages and files carry the content security policy of documents and the other security headers,
   * on success and on refusal alike: a file that does not exist is answered by the same chain.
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

  /** A browser that already has the current page gets an empty 304 instead of the document. */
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
   * The files a page loads are served with the type the browser requires under {@code nosniff} (a
   * script or style sheet with another type is refused by the browser) and may be kept for a year:
   * the build names each file after its content, so the same name is always the same file.
   */
  @ParameterizedTest
  @CsvSource({SCRIPT + ",text/javascript", STYLE_SHEET + ",text/css"})
  void theFilesOfAPageAreServedWithTheirTypeAndCachedAsImmutable(String path, String type) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith(type));
    assertThat(response.headers().firstValue("Cache-Control"))
        .hasValue("max-age=31536000, public, immutable");
    // Would only publish when the image was built; nothing revalidates an immutable file.
    assertThat(response.headers().firstValue("Last-Modified")).isEmpty();
    assertThat(response.body()).contains("Stands in for a built");
  }

  /**
   * A style sheet or script travels compressed to a browser that accepts it, and as it is to a
   * client that does not ask. {@code Vary} tells any cache in between that the two differ.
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
   * Compression is a list of the interface's text types and nothing else. No JSON type is on it: an
   * API answer is never compressed, so the size of a compressed body cannot leak what it carries. A
   * type added here has to be argued for in review, not slipped in.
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
   * A file that is not in the build is a 404 of the error contract, never stored: after the next
   * deployment the same name may exist.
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

  // ------------------------------------------------------------------ what stays closed

  /**
   * Only the addresses of the catalog are pages. File names of the build, a trailing slash, a
   * document that is in the build but not in the catalog, the development-only style guide and
   * anything else are denied by the catch-all chain exactly like any unknown route, so the answer
   * does not even reveal which files exist.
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
   * The public surface is read-only: any other method on a page or on a file never enters the chain
   * of the pages and is denied by the catch-all chain, without creating a session.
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
   * Leaving the assets directory. {@code unlisted.html} sits one level above it in the build and is
   * not in the catalog; no spelling of "one level up" reaches it. The requests are written to the
   * socket as they are, because an HTTP client would normalize the path before sending it.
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

  // ------------------------------------------------------------------ pages and sessions

  /** A successful sign-in lands on a page of the catalog, which the signed-in browser receives. */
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
   * The chain of the pages ignores the session cookie a browser sends along: a page request does
   * not count as activity. Twenty-nine idle minutes, a page view, two more minutes: the session is
   * over at the thirty-minute limit as if the page had never been requested. Only requests to the
   * browser API, which go through the session rules, keep a session alive.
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
   * The page is the same document with or without a session: it carries no data of the signed-in
   * person, which is what makes serving it publicly safe.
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
