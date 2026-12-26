package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.RequestRateLimitedException;
import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Charge;
import com.guilhermedosantoss.nexus.bootstrap.security.RateLimitPolicy.Stage;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Refuses a request with {@code 429 request.rate_limited} and a {@code Retry-After} header when one
 * of the limits it is charged against is exhausted (SEC-02, ADR-019).
 *
 * <p>Placed inside each security filter chain, after the header writer, so the refusal carries the
 * same security headers as any other answer, and at the position its stage needs: the
 * before-authentication stage ahead of token validation, the after-authentication stage once the
 * caller is known (see {@link HttpSecurityConfiguration}). The refusal is rendered by the MVC
 * exception resolver, like every other error, so its format is defined in one place.
 *
 * <p>A refused request goes no further: nothing reaches the database, and no business code runs.
 * Container ERROR dispatches are not charged again ({@link OncePerRequestFilter} skips them).
 */
final class RateLimitFilter extends OncePerRequestFilter {

  private final RateLimitPolicy policy;
  private final List<Stage> stages;
  private final HandlerExceptionResolver exceptionResolver;

  /**
   * Creates the filter.
   *
   * @param policy decides the charges
   * @param stages stages evaluated by this instance, in order
   * @param exceptionResolver renders the refusal as the application's error document
   */
  RateLimitFilter(
      RateLimitPolicy policy, List<Stage> stages, HandlerExceptionResolver exceptionResolver) {
    this.policy = Objects.requireNonNull(policy, "policy");
    this.stages = List.copyOf(stages);
    this.exceptionResolver = Objects.requireNonNull(exceptionResolver, "exceptionResolver");
  }

  /**
   * One marker per stage set. The integration chain holds two instances of this class (one per
   * stage); with the default marker, named after the class, the second instance would see the first
   * one's marker and skip the request without charging anything.
   */
  @Override
  protected String getAlreadyFilteredAttributeName() {
    return RateLimitFilter.class.getName() + stages + ".FILTERED";
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    for (Stage stage : stages) {
      for (Charge charge : policy.charges(stage, request)) {
        Duration wait = charge.limiter().acquire(charge.key());
        if (!wait.isZero()) {
          policy.recordRefusal(charge.limiter());
          refuse(request, response, wait);
          return;
        }
      }
    }
    chain.doFilter(request, response);
  }

  private void refuse(HttpServletRequest request, HttpServletResponse response, Duration wait) {
    if (exceptionResolver.resolveException(
            request, response, null, new RequestRateLimitedException(wait))
        == null) {
      // Fail closed: if no handler wrote a body, the request is still refused.
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    }
  }
}
