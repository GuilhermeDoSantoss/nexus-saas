package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Rules of the error document that depend on caller input or on a status the catalogue does not
 * list: what is echoed as {@code instance} and which members a bare status produces.
 */
class ProblemDetailFactoryTest {

  private final ProblemDetailFactory problems = new ProblemDetailFactory();

  /**
   * The path is caller input echoed in the response. Path parameters are where a container accepts
   * a session id, and a leading double slash turns the path into a reference to another host.
   */
  @ParameterizedTest
  @CsvSource({
    "/api/v1/projects/42,                         /api/v1/projects/42",
    "/api/v1/projects;jsessionid=SECRET/42,       /api/v1/projects/42",
    "/api/v1/projects/42;v=1;x=SECRET,            /api/v1/projects/42",
    "//attacker.example/api,                      /attacker.example/api",
    "///attacker.example/api;jsessionid=SECRET,   /attacker.example/api"
  })
  void instanceIsThePathReducedToWhatIdentifiesTheResource(String requested, String instance) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", requested);

    ProblemDetail problem = problems.create(PlatformError.ROUTE_NOT_FOUND, request);

    assertThat(problem.getInstance()).hasToString(instance);
  }

  /** On the ERROR dispatch the current path is the error page; the original one is reported. */
  @Test
  void instanceOfAnErrorDispatchIsTheOriginalPathReducedTheSameWay() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
    request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/ok;jsessionid=SECRET");

    ProblemDetail problem = problems.create(PlatformError.REQUEST_REJECTED, request);

    assertThat(problem.getInstance()).hasToString("/api/v1/ok");
  }

  /**
   * A client error outside the catalogue keeps its status and uses the RFC 9457 default type. Type
   * and title are asserted on the object the JSON is written from: the framework omits unset
   * members, so a missing value here is a missing member in the response.
   */
  @ParameterizedTest
  @CsvSource({"429, Too Many Requests", "418, I'm a teapot", "499, Client error"})
  void clientErrorOutsideTheCatalogueUsesTheDefaultTypeWithATitle(int status, String title) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/anything");

    ProblemDetail problem = problems.forStatus(HttpStatusCode.valueOf(status), request);

    assertThat(problem.getStatus()).isEqualTo(status);
    assertThat(problem.getType()).hasToString("about:blank");
    assertThat(problem.getTitle()).isEqualTo(title);
    assertThat(problem.getProperties()).containsEntry("code", "request.rejected");
  }

  /** An unknown server error must never be more specific than "internal error". */
  @Test
  void serverErrorOutsideTheCatalogueIsAnInternalError() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/anything");

    ProblemDetail problem = problems.forStatus(HttpStatusCode.valueOf(507), request);

    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getType()).hasToString("/problems/internal-error");
    assertThat(problem.getProperties()).containsEntry("code", "platform.internal_error");
  }
}
