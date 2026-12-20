package com.guilhermedosantoss.nexus.bootstrap.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Gives every request a correlation id, exposes it to the logging context and returns it to the
 * caller.
 *
 * <p>Ordering matters: the filter runs before the security filter chain, so a request rejected by
 * authentication is logged and answered with an id too. Moving it after security would leave
 * exactly the rejected requests, the ones most often investigated, without correlation.
 *
 * <p>The logging context is thread-bound and request threads are pooled. The id is therefore
 * removed in a {@code finally} block: without it, a thread would carry the id of the previous
 * request into whatever it logs next.
 *
 * <p>The filter also runs on the container's ERROR dispatch (a second pass over the same request,
 * made after the first one finished and cleared the context). The id is recovered from a request
 * attribute so that the error response and its log entry keep the id of the original request.
 * Asynchronous dispatches are not covered: the application does not use them, and code that hands
 * work to another thread must pass the id explicitly.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

  /** The ERROR dispatch must be filtered: it is where container-level errors are rendered. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String correlationId = (String) request.getAttribute(CorrelationId.REQUEST_ATTRIBUTE);
    if (correlationId == null) {
      correlationId = CorrelationId.acceptOrGenerate(request.getHeader(CorrelationId.HEADER));
      request.setAttribute(CorrelationId.REQUEST_ATTRIBUTE, correlationId);
    }
    // Set before the chain runs: a response committed early by a later filter still carries it.
    response.setHeader(CorrelationId.HEADER, correlationId);

    MDC.put(CorrelationId.MDC_KEY, correlationId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(CorrelationId.MDC_KEY);
    }
  }
}
