package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.observability.CorrelationId;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/**
 * Builds every error body of the application, so the contract is defined in exactly one place.
 *
 * <p>Members written on every problem: {@code type}, {@code title}, {@code status}, {@code detail},
 * {@code instance} and the extensions {@code code} and {@code correlationId}. Validation problems
 * add {@code details}. Nothing else is ever added: in particular no exception class, message, stack
 * trace or timestamp, which is what keeps internal information out of responses.
 *
 * <p>Callers pass texts that are already safe to publish. This class never reads an exception.
 */
@Component
class ProblemDetailFactory {

  static final String CODE = "code";
  static final String CORRELATION_ID = "correlationId";
  static final String DETAILS = "details";

  /** Problem for a failure detected by the platform itself. */
  ProblemDetail create(PlatformError error, HttpServletRequest request) {
    return create(error.type(), error.code(), error.detail(), request);
  }

  /**
   * Problem for a platform failure that names the offending fields or parameters.
   *
   * @param violations rejected fields; never contains the rejected values
   */
  ProblemDetail create(
      PlatformError error, List<ProblemViolation> violations, HttpServletRequest request) {
    ProblemDetail problem = create(error, request);
    if (!violations.isEmpty()) {
      problem.setProperty(DETAILS, violations.stream().map(ProblemDetailFactory::asJson).toList());
    }
    return problem;
  }

  /**
   * Problem for a business failure reported by a module.
   *
   * @param detail text the module declared safe for the caller
   */
  ProblemDetail create(
      ProblemType type, ErrorCode code, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(type.status(), detail);
    problem.setType(type.uri());
    problem.setTitle(type.title());
    return complete(problem, code, request);
  }

  /**
   * Problem for a bare status code reported by the framework or by the servlet container.
   *
   * <p>A client error outside the catalogue keeps its status and uses the RFC 9457 default type
   * ({@code about:blank}, title equal to the HTTP reason phrase) instead of borrowing the type of
   * another status.
   */
  ProblemDetail forStatus(HttpStatusCode status, HttpServletRequest request) {
    PlatformError error = PlatformError.ofStatus(status);
    if (error == PlatformError.REQUEST_REJECTED
        && status.value() != error.type().status().value()) {
      ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, error.detail());
      return complete(problem, error.code(), request);
    }
    return create(error, request);
  }

  private static ProblemDetail complete(
      ProblemDetail problem, ErrorCode code, HttpServletRequest request) {
    problem.setInstance(instanceOf(request));
    problem.setProperty(CODE, code.value());
    CorrelationId.of(request).ifPresent(id -> problem.setProperty(CORRELATION_ID, id));
    return problem;
  }

  /**
   * Path of the request that failed, without the query string: a query string may carry values the
   * caller did not expect to see repeated in a response body or stored by an intermediary.
   *
   * <p>During the container's ERROR dispatch the current path is the error page, so the original
   * path is read from the attribute the Servlet specification defines for it.
   */
  private static URI instanceOf(HttpServletRequest request) {
    Object forwardedFrom = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
    String path = forwardedFrom instanceof String original ? original : request.getRequestURI();
    try {
      return URI.create(path);
    } catch (IllegalArgumentException unparseablePath) {
      // The path is caller input. An occurrence that cannot be expressed as a URI reference is
      // reported without an instance instead of turning one error into another.
      return null;
    }
  }

  private static Map<String, String> asJson(ProblemViolation violation) {
    Map<String, String> json = new LinkedHashMap<>();
    if (violation.field() != null) {
      json.put("field", violation.field());
    }
    json.put("code", violation.code());
    json.put("message", violation.message());
    return json;
  }
}
