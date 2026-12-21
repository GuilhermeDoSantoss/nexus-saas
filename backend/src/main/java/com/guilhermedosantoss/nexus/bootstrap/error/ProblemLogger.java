package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Writes the log entry that corresponds to an error response.
 *
 * <p>The response carries only what is safe to publish; the log entry carries the rest (the
 * exception and its stack trace for server errors). Both share the correlation id, which is already
 * in the logging context, so an operator goes from the id a customer quotes to the cause.
 *
 * <p>Levels follow who has to act: {@code ERROR} for server errors (someone must look), {@code
 * WARN} for a denied operation (may be an attack or a misconfigured role), {@code INFO} for other
 * client errors and {@code DEBUG} for unauthenticated requests, which arrive in bulk from scanners
 * and would bury the useful entries.
 *
 * <p>The raw request path is never logged: paths can embed secrets such as invitation tokens. The
 * route pattern is logged instead when a handler was matched.
 */
@Component
class ProblemLogger {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProblemLogger.class);
  private static final String FORMAT = "HTTP problem status={} code={} method={} route={}";
  private static final String UNMATCHED_ROUTE = "-";

  /**
   * Records the problem.
   *
   * @param cause exception that produced the problem, or {@code null} when only a status is known;
   *     its stack trace is written for server errors only
   */
  void record(ProblemDetail problem, HttpServletRequest request, Throwable cause) {
    int status = problem.getStatus();
    Object code = problem.getProperties() == null ? null : problem.getProperties().get("code");
    String method = request.getMethod();
    String route = routeOf(request);

    if (status >= 500) {
      LOGGER.error(FORMAT, status, code, method, route, cause);
    } else if (status == 403) {
      LOGGER.warn(FORMAT, status, code, method, route);
    } else if (status == 401) {
      LOGGER.debug(FORMAT, status, code, method, route);
    } else {
      LOGGER.info(FORMAT, status, code, method, route);
    }
  }

  private static String routeOf(HttpServletRequest request) {
    // On the ERROR dispatch the matched pattern is the error page itself, which says nothing.
    if (request.getDispatcherType() != DispatcherType.REQUEST) {
      return UNMATCHED_ROUTE;
    }
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    return pattern == null ? UNMATCHED_ROUTE : pattern.toString();
  }
}
