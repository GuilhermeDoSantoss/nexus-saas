package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Which format each problem leaves in, and which page stands for it. What a browser receives over
 * HTTP, headers included, is proved by {@code ErrorPageNegotiationIntegrationTest}.
 */
class ProblemRepresentationTest {

  private static final String BROWSER = "text/html,application/xhtml+xml,*/*;q=0.8";
  private static final String SIGN_IN_RETURN = "/login/oauth2/code/keycloak";

  private final ProblemDetailFactory problems = new ProblemDetailFactory();
  // Each document is its own file name plus the mark, so the assertions see which one was chosen.
  private final ProblemRepresentation representation =
      new ProblemRepresentation(
          new ErrorPages(file -> (file + " {{supportCode}}").getBytes(StandardCharsets.UTF_8)));

  @ParameterizedTest
  @CsvSource({
    "AUTHENTICATION_REQUIRED,/any-address,not-found.html",
    "ROUTE_NOT_FOUND,/assets/gone.js,not-found.html",
    "REQUEST_REJECTED,/refused,not-found.html",
    "ACCESS_DENIED,/any-address,not-found.html",
    "LOGIN_FAILED," + SIGN_IN_RETURN + ",sign-in-failed.html",
    // The provider could not be reached: the pending sign-in is spent, so it starts again.
    "DEPENDENCY_UNAVAILABLE," + SIGN_IN_RETURN + ",sign-in-failed.html",
    "INTERNAL_ERROR," + SIGN_IN_RETURN + ",sign-in-failed.html",
    // Refused before it was processed: opening the same address again works.
    "RATE_LIMITED," + SIGN_IN_RETURN + ",unavailable.html",
    "SESSION_EXPIRED,/oauth2/authorization/keycloak,sign-in-failed.html",
    "RATE_LIMITED,/oauth2/authorization/keycloak,unavailable.html",
    "RATE_LIMITED,/home,unavailable.html",
    "DEPENDENCY_UNAVAILABLE,/home,unavailable.html",
    "INTERNAL_ERROR,/home,unavailable.html",
  })
  void aPersonReceivesThePageThatSaysWhatToDoNext(PlatformError error, String path, String file) {
    MockHttpServletRequest request = browserAt(path);
    ProblemDetail problem = problems.create(error, request);

    ResponseEntity<Object> answer = representation.of(problem, HttpHeaders.EMPTY, request);

    assertThat(documentOf(answer)).startsWith(file);
    assertThat(answer.getHeaders().getContentType()).hasToString("text/html;charset=UTF-8");
    assertThat(answer.getStatusCode().value()).isEqualTo(error.type().status().value());
  }

  /** A status without a registered name is still a client error, and must not break the answer. */
  @Test
  void anUnregisteredStatusKeepsItsNumber() {
    MockHttpServletRequest request = browserAt("/refused");

    ResponseEntity<Object> answer =
        representation.of(
            problems.forStatus(HttpStatusCode.valueOf(499), request), HttpHeaders.EMPTY, request);

    assertThat(answer.getStatusCode().value()).isEqualTo(499);
    assertThat(documentOf(answer)).startsWith("not-found.html");
  }

  /** The APIs publish one error format, and keep it even for a browser. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/app/api/v1/organizations",
        "/app/logout",
        "/api/v1/organizations/1/projects",
        "/api/v2/anything",
        "/actuator/env",
        // The root of each, which its own security chain answers like the rest.
        "/app",
        "/api",
        "/actuator"
      })
  void theApisAnswerJsonEvenToABrowser(String path) {
    MockHttpServletRequest request = browserAt(path);
    ProblemDetail problem = problems.create(PlatformError.AUTHENTICATION_REQUIRED, request);

    ResponseEntity<Object> answer = representation.of(problem, HttpHeaders.EMPTY, request);

    assertThat(answer.getBody()).isSameAs(problem);
    assertThat(answer.getHeaders().isEmpty()).isTrue();
  }

  /** An address that merely begins with the same letters is not one of an API. */
  @ParameterizedTest
  @ValueSource(strings = {"/application", "/app-other", "/apiary", "/actuators"})
  void anAddressThatOnlyLooksLikeAnApiIsNotOne(String path) {
    MockHttpServletRequest request = browserAt(path);

    ResponseEntity<Object> answer =
        representation.of(
            problems.create(PlatformError.AUTHENTICATION_REQUIRED, request),
            HttpHeaders.EMPTY,
            request);

    assertThat(documentOf(answer)).startsWith("not-found.html");
  }

  /** Every problem of the platform, unchanged, for a client that did not ask for a page. */
  @ParameterizedTest
  @EnumSource(PlatformError.class)
  void aProgramReceivesTheProblemItself(PlatformError error) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/any-address");
    request.addHeader("Accept", "*/*");
    ProblemDetail problem = problems.create(error, request);

    ResponseEntity<Object> answer = representation.of(problem, HttpHeaders.EMPTY, request);

    assertThat(answer.getBody()).isSameAs(problem);
    assertThat(answer.getStatusCode().value()).isEqualTo(problem.getStatus());
    assertThat(answer.getHeaders().isEmpty()).isTrue();
  }

  /** What the failure adds to the answer reaches both formats. */
  @ParameterizedTest
  @ValueSource(strings = {BROWSER, "application/json"})
  void theHeadersOfTheFailureAreKeptInBothFormats(String accept) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/home");
    request.addHeader("Accept", accept);
    HttpHeaders headers = new HttpHeaders();
    headers.set(HttpHeaders.RETRY_AFTER, "7");

    ResponseEntity<Object> answer =
        representation.of(problems.create(PlatformError.RATE_LIMITED, request), headers, request);

    assertThat(answer.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("7");
  }

  /** A problem without a path or without an id is still answered: this is the last step. */
  @Test
  void aProblemWithoutAPathOrAnIdentifierIsStillAnswered() {
    ProblemDetail bare = ProblemDetail.forStatus(503);

    ResponseEntity<Object> answer =
        representation.of(bare, HttpHeaders.EMPTY, browserAt("/ignored"));

    assertThat(answer.getStatusCode().value()).isEqualTo(503);
    assertThat(documentOf(answer)).isEqualTo("unavailable.html -");
  }

  private static MockHttpServletRequest browserAt(String path) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
    request.addHeader("Accept", BROWSER);
    return request;
  }

  private static String documentOf(ResponseEntity<Object> answer) {
    assertThat(answer.getBody()).isInstanceOf(byte[].class);
    return new String((byte[]) answer.getBody(), StandardCharsets.UTF_8);
  }
}
