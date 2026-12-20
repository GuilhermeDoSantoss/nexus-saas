package com.guilhermedosantoss.nexus.bootstrap.observability;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Rules of the correlation id: where it travels, which inbound values are accepted and how a new
 * one is generated.
 *
 * <p>The inbound header is written by the caller, so it is untrusted input that ends up in log
 * lines and in response bodies. It is accepted only when it is short and made of characters that
 * cannot break a log line, a JSON string or an HTTP header. Anything else is silently replaced by a
 * generated id; the request itself is never refused because of it.
 *
 * <p>A caller-supplied id is a search key, not an identity: it is not guaranteed to be unique and
 * proves nothing about who sent the request.
 */
public final class CorrelationId {

  /** Request and response header that carries the id. */
  public static final String HEADER = "X-Correlation-Id";

  /** Key under which the id is exposed to the logging context for the duration of a request. */
  public static final String MDC_KEY = "correlationId";

  /**
   * Request attribute that keeps the id for the whole lifetime of the request, including the
   * container's ERROR dispatch, which runs after the logging context has been cleared.
   */
  static final String REQUEST_ATTRIBUTE = CorrelationId.class.getName() + ".value";

  /**
   * 8 to 64 characters from a conservative alphabet, starting with a letter or digit. It admits
   * UUIDs, ULIDs and the usual gateway formats, and excludes whitespace, quotes, control characters
   * and separators, which is what makes the value safe to log and to echo.
   */
  private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{7,63}");

  private CorrelationId() {}

  /**
   * Returns the inbound value when it is acceptable, or a newly generated id otherwise.
   *
   * @param inbound value of the inbound header, possibly {@code null} or hostile
   */
  static String acceptOrGenerate(String inbound) {
    if (inbound != null && ACCEPTED.matcher(inbound).matches()) {
      return inbound;
    }
    return UUID.randomUUID().toString();
  }

  /**
   * Id bound to the request by {@link CorrelationIdFilter}. Empty only when the filter did not run,
   * which does not happen for requests served by the application.
   */
  public static Optional<String> of(HttpServletRequest request) {
    return Optional.ofNullable((String) request.getAttribute(REQUEST_ATTRIBUTE));
  }
}
