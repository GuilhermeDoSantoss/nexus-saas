package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * What the error page does with each thing the servlet container can report to it.
 *
 * <p>Filter failures normally never get here, because {@code ProblemTranslationFilter} renders them
 * first. The exception branch is the fallback for what that filter lets through, and is pinned here
 * because no HTTP test reaches it any more.
 */
class ContainerErrorControllerTest {

  private final ContainerErrorController controller =
      new ContainerErrorController(
          new ProblemDetailFactory(),
          new ProblemLogger(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()),
          new ProblemRepresentation(new ErrorPages(file -> new byte[0])));
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");

  /**
   * The exception is thrown again, unwrapped, so that the global handler classifies it by the same
   * rules it applies to controllers.
   */
  @Test
  void exceptionReportedByTheContainerIsRethrownUnwrapped() {
    IllegalStateException cause = new IllegalStateException("root cause");
    request.setAttribute(
        RequestDispatcher.ERROR_EXCEPTION, new ServletException("wrapped by the container", cause));

    assertThatThrownBy(() -> controller.handle(request, new MockHttpServletResponse()))
        .isSameAs(cause);
  }

  @Test
  void bareStatusIsRenderedFromTheStatus() throws Exception {
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);
    request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/refused");

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(400);
    assertThat(problemOf(response).getProperties()).containsEntry("code", "request.rejected");
    assertThat(problemOf(response).getInstance()).hasToString("/api/v1/refused");
  }

  /**
   * A {@code java.lang.Error} is not thrown again: a failure raised during the ERROR dispatch would
   * leave the caller with an empty response. Whatever status the container proposed, it is a 500.
   */
  @Test
  void errorIsRenderedAsAnInternalErrorWithoutBeingRethrown() throws Exception {
    request.setAttribute(
        RequestDispatcher.ERROR_EXCEPTION, new ServletException(new LinkageError("broken")));
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
    assertThat(problemOf(response).getProperties())
        .containsEntry("code", "platform.internal_error");
  }

  /** A status outside the error range is a container inconsistency, not something to echo. */
  @Test
  void implausibleStatusIsAnInternalError() throws Exception {
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 200);

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
  }

  private static ProblemDetail problemOf(ResponseEntity<Object> response) {
    return (ProblemDetail) response.getBody();
  }
}
