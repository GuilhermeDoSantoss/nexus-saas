package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Renders the errors the servlet container reports on its own: a status set through {@code
 * sendError} (a request refused by the HTTP firewall, for example) and the exceptions that {@link
 * ProblemTranslationFilter} deliberately lets through or cannot see (a {@code java.lang.Error}, a
 * failure in a filter that runs before it).
 *
 * <p>The servlet container handles those by dispatching the request again, with dispatcher type
 * ERROR, to the error page. This controller is that page. It replaces the error controller Spring
 * Boot registers by default, whose body is not a problem document.
 *
 * <p>It is reachable only through that internal dispatch: an external request to the error path is
 * a normal request and is denied by the catch-all security chain.
 *
 * <p>Errors the container produces before it selects the application (a header block above the
 * limit, an encoded slash in the path) never reach this page: {@link ContainerProblemReportValve}
 * gives them the same format at the container level.
 */
@RestController
class ContainerErrorController implements ErrorController {

  private final ProblemDetailFactory problems;
  private final ProblemLogger problemLogger;
  private final ProblemRepresentation representation;

  ContainerErrorController(
      ProblemDetailFactory problems,
      ProblemLogger problemLogger,
      ProblemRepresentation representation) {
    this.problems = problems;
    this.problemLogger = problemLogger;
    this.representation = representation;
  }

  /**
   * Handles the ERROR dispatch.
   *
   * <p>When an exception caused it, the exception is thrown again so that {@link
   * GlobalProblemHandler} classifies it exactly as it would have inside a controller: one mapping
   * for both paths. When only a status is known, the problem is built from the status.
   *
   * <p>The mapping reads the same property Spring Boot uses to register the error page with the
   * container, so the two cannot point to different paths.
   *
   * @throws Exception the original failure, for the global handler to translate
   */
  @RequestMapping("${spring.web.error.path:/error}")
  ResponseEntity<Object> handle(HttpServletRequest request, HttpServletResponse response)
      throws Exception {
    // The HTTP firewall refuses a request before a chain is chosen, and the filter that writes the
    // security headers does not run again during this dispatch.
    ApiResponseHeaders.addMissingTo(response);
    Throwable failure = (Throwable) request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
    while (failure instanceof ServletException wrapper && wrapper.getCause() != null) {
      // Filters report failures wrapped by the container; the cause is what must be classified.
      failure = wrapper.getCause();
    }
    if (failure instanceof Exception exception) {
      throw exception;
    }

    // No exception, or a java.lang.Error: the latter is not thrown again because a failure raised
    // during the ERROR dispatch leaves the caller with an empty response.
    ProblemDetail problem = problems.forStatus(statusOf(request, failure), request);
    problemLogger.record(problem, request, failure);
    return representation.of(problem, HttpHeaders.EMPTY, request);
  }

  private static HttpStatusCode statusOf(HttpServletRequest request, Throwable failure) {
    Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    if (failure == null && status instanceof Integer code && code >= 400 && code <= 599) {
      return HttpStatusCode.valueOf(code);
    }
    return HttpStatus.INTERNAL_SERVER_ERROR;
  }
}
