package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPage;
import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Last step of every error answer the application gives: the problem already exists, was classified
 * and logged, and this class decides in which format it leaves ({@code WEB-10}). The one error that
 * does not come through here is a request the servlet container refuses while reading it, always
 * answered in JSON ({@link ContainerProblemReportValve}).
 *
 * <p>A program receives the JSON document of the contract (RFC 9457). A person who opened an
 * address in the browser receives a page of the interface, because raw JSON tells them neither what
 * happened nor what to do next. <strong>Only the format is negotiated.</strong> The status, the
 * headers ({@code Retry-After}, {@code Allow}, the correlation id), the log entry and the metric
 * are the same either way, so a refusal cannot be softened, hidden or told apart by asking for
 * HTML.
 *
 * <p>The APIs and the operational endpoints always answer JSON, even to a browser: their contract
 * publishes one error format, and an address of theirs typed by hand is somebody inspecting the
 * API, who wants to see exactly that.
 *
 * <p>The page carries the content security policy of documents, set here because the chain that
 * refused the request may be one of the JSON answers, whose policy forbids the page its own style
 * sheet. The answer leaves with this policy alone, whichever comes first: the header writers of the
 * chains only fill in what is absent, and a header already written is replaced by the one of the
 * answer. Two policies would be enforced together. No {@code Vary} is sent: an error is never
 * stored ({@code no-store}).
 */
@Component
class ProblemRepresentation {

  /** Addresses whose callers are programs, each with everything below it. */
  private static final List<String> JSON_ONLY = List.of("/app/", "/api/", "/actuator/");

  /** Where the identity provider returns the browser to finish a sign-in. */
  private static final String SIGN_IN_RETURN = "/login/oauth2/code/";

  private final ErrorPages pages;

  ProblemRepresentation(ErrorPages pages) {
    this.pages = pages;
  }

  /**
   * Builds the answer that carries a problem.
   *
   * @param problem what happened, as published
   * @param headers headers the failure adds to the answer
   * @param request the request being answered
   * @return the problem itself, or the page that stands for it, with the status of the problem
   */
  ResponseEntity<Object> of(
      ProblemDetail problem, HttpHeaders headers, HttpServletRequest request) {
    ResponseEntity.BodyBuilder answer = ResponseEntity.status(problem.getStatus()).headers(headers);
    String path = pathOf(problem);
    // The slash makes "/api" one of these addresses and keeps "/apiary" out of them.
    if (JSON_ONLY.stream().anyMatch((path + "/")::startsWith)
        || !BrowserNavigation.asksForADocument(request)) {
      return answer.body(problem);
    }
    return answer
        .contentType(PageResponseHeaders.CONTENT_TYPE)
        .header("Content-Security-Policy", PageResponseHeaders.CONTENT_SECURITY_POLICY)
        .body(pages.document(pageFor(problem, path), supportCodeOf(problem)));
  }

  /**
   * The page of a problem: what the person can do next, not what went wrong inside.
   *
   * <p>The order matters. Too many requests is asked first because it says nothing about the
   * address, and opening the same one again a little later works, the return of a sign-in included:
   * it was refused before it was processed. Any other failure of that return is a sign-in to start
   * again, an unreachable identity provider too, since the pending sign-in was already spent.
   */
  private static ErrorPage pageFor(ProblemDetail problem, String path) {
    if (problem.getStatus() == HttpStatus.TOO_MANY_REQUESTS.value()) {
      return ErrorPage.UNAVAILABLE;
    }
    if (path.startsWith(SIGN_IN_RETURN)
        || PlatformError.SESSION_EXPIRED
            .code()
            .value()
            .equals(member(problem, ProblemDetailFactory.CODE))) {
      return ErrorPage.SIGN_IN_FAILED;
    }
    return HttpStatusCode.valueOf(problem.getStatus()).is5xxServerError()
        ? ErrorPage.UNAVAILABLE
        : ErrorPage.NOT_FOUND;
  }

  /**
   * Path the problem reports. Read from the problem and not from the request, because during the
   * container's ERROR dispatch the request is for the error page.
   */
  private static String pathOf(ProblemDetail problem) {
    URI instance = problem.getInstance();
    return instance == null || instance.getPath() == null ? "" : instance.getPath();
  }

  /** What the person reads to support; a dash in the case no request reaches, one without an id. */
  private static String supportCodeOf(ProblemDetail problem) {
    Object correlationId = member(problem, ProblemDetailFactory.CORRELATION_ID);
    return correlationId == null ? "-" : correlationId.toString();
  }

  private static Object member(ProblemDetail problem, String name) {
    Map<String, Object> properties = problem.getProperties();
    return properties == null ? null : properties.get(name);
  }
}
