package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Translates an exception thrown by a servlet filter into the application's error document, while
 * the request is still being processed.
 *
 * <p>Why it exists: the MVC exception handler only sees what happens inside the dispatcher servlet.
 * An exception thrown earlier (by the security filter chain when the identity provider's keys
 * cannot be fetched, or by any other filter) would travel up to the servlet container, which logs
 * it with its own logger and stack trace, outside the logging context of the request, and only then
 * dispatches to the error page, where it would be logged a second time. During an identity provider
 * outage that is two stack traces per request, one of them without a correlation id.
 *
 * <p>This filter catches the exception first and hands it to the same resolver the controllers use,
 * so the failure is classified by one set of rules, answered once and logged once with the
 * correlation id.
 *
 * <p>Ordering is part of the contract:
 *
 * <ul>
 *   <li>it runs after {@code CorrelationIdFilter}, so the logging context still holds the id when
 *       the problem is logged;
 *   <li>it runs before the security filter chain and every other filter that can fail, so their
 *       exceptions pass through it.
 * </ul>
 *
 * <p>What is deliberately left to the container, and therefore to {@link ContainerErrorController}:
 *
 * <ul>
 *   <li>{@code java.lang.Error}: never caught here;
 *   <li>{@code IOException}: in a filter chain it almost always means the client went away, and
 *       there is nobody left to answer;
 *   <li>a response that is already committed: nothing can be rewritten, so the exception is thrown
 *       again unchanged;
 *   <li>an exception the resolver could not render (it returns {@code null}): thrown again;
 *   <li>statuses set with {@code sendError}, which are not exceptions.
 * </ul>
 */
@Component
@Order(ProblemTranslationFilter.ORDER)
class ProblemTranslationFilter extends OncePerRequestFilter {

  /**
   * Two positions after the correlation id filter. The position in between is used by the HTTP
   * observation filter of Spring Boot, which has to stay outside this filter: it reads the final
   * status of the response, and here an exception has already become that status.
   */
  static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 2;

  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Creates the filter.
   *
   * @param exceptionResolver the composite MVC resolver. The qualifier is required: several beans
   *     implement the interface and only this one reaches the global exception handler
   */
  ProblemTranslationFilter(
      @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) {
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      filterChain.doFilter(request, response);
    } catch (RuntimeException | ServletException failure) {
      if (response.isCommitted() || !render(failure, request, response)) {
        throw failure;
      }
    }
  }

  /**
   * Asks the MVC resolver to write the error document.
   *
   * @return {@code false} when no handler took the exception, so the caller lets it propagate
   */
  private boolean render(
      Exception failure, HttpServletRequest request, HttpServletResponse response) {
    Throwable cause = failure;
    while (cause instanceof ServletException wrapper && wrapper.getCause() != null) {
      // The dispatcher servlet wraps what it could not handle; the cause is what is classified.
      cause = wrapper.getCause();
    }
    if (!(cause instanceof Exception exception)) {
      return false;
    }
    // Discards anything buffered before the failure, so the error document is the whole body.
    // The resolver then sets the status and the content type.
    response.resetBuffer();
    // The filters between this one and the security chains refuse before a chain wrote anything. An
    // exception that crossed a chain finds the headers written: the chain does it on the way out.
    ApiResponseHeaders.addMissingTo(response);
    return exceptionResolver.resolveException(request, response, null, exception) != null;
  }
}
