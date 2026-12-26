package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.observability.CorrelationId;
import com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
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

  /** RFC 9457 default type: the problem has no semantics beyond those of its HTTP status. */
  private static final URI DEFAULT_TYPE = URI.create("about:blank");

  /** Title of a default-type problem whose status code has no registered reason phrase. */
  private static final String UNREGISTERED_STATUS_TITLE = "Client error";

  /** A path parameter: a semicolon and everything up to the end of its path segment. */
  private static final Pattern PATH_PARAMETERS = Pattern.compile(";[^/]*");

  private static final Pattern LEADING_SLASHES = Pattern.compile("^/{2,}");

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
   *
   * <p>Both members are written explicitly. The framework leaves {@code type} unset by default and
   * derives the title only for status codes it knows, and an unset member is omitted from the JSON
   * document, which would break the promise that every error carries the same members.
   */
  ProblemDetail forStatus(HttpStatusCode status, HttpServletRequest request) {
    PlatformError error = PlatformError.ofStatus(status);
    if (error == PlatformError.REQUEST_REJECTED
        && status.value() != error.type().status().value()) {
      ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, error.detail());
      problem.setType(DEFAULT_TYPE);
      HttpStatus registered = HttpStatus.resolve(status.value());
      problem.setTitle(
          registered == null ? UNREGISTERED_STATUS_TITLE : registered.getReasonPhrase());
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
   * Path of the request that failed, reduced to what identifies the resource.
   *
   * <p>The path is caller input that is echoed in a response body, so everything that is not needed
   * to identify the resource is removed:
   *
   * <ul>
   *   <li>the query string, which is never part of {@code getRequestURI()};
   *   <li>path parameters ({@code ;name=value}), which is where a servlet container accepts a
   *       session id and which the HTTP firewall rejects for that reason;
   *   <li>repeated leading slashes, because {@code //host/path} is a network-path reference: a
   *       consumer that resolves {@code instance} would read {@code host} as an authority.
   * </ul>
   *
   * <p>No length limit is applied here: the container already bounds the request line, and a
   * truncated path would name a different resource.
   *
   * <p>During the container's ERROR dispatch the current path is the error page, so the original
   * path is read from the attribute the Servlet specification defines for it.
   */
  private static URI instanceOf(HttpServletRequest request) {
    Object forwardedFrom = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
    String rawPath = forwardedFrom instanceof String original ? original : request.getRequestURI();
    if (rawPath == null) {
      // A request the container refused before it could read the request line has no path.
      return null;
    }
    String path = PATH_PARAMETERS.matcher(rawPath).replaceAll("");
    path = LEADING_SLASHES.matcher(path).replaceFirst("/");
    try {
      return URI.create(path);
    } catch (IllegalArgumentException unparseablePath) {
      // An occurrence that cannot be expressed as a URI reference is reported without an instance
      // instead of turning one error into another.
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
