package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * Decisions of the filter that translates failures raised before the controllers: what it hands to
 * the exception resolver and, just as important, what it must leave to the servlet container.
 *
 * <p>The rendering itself (status, body, single correlated log entry) is proven over HTTP by {@code
 * ProblemDetailsIntegrationTest} and {@code IdentityProviderOutageIntegrationTest}.
 */
class ProblemTranslationFilterTest {

  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/any");
  private final MockHttpServletResponse response = new MockHttpServletResponse();
  private final List<Exception> handedOver = new ArrayList<>();

  private final HandlerExceptionResolver rendering =
      (req, res, handler, failure) -> {
        handedOver.add(failure);
        return new ModelAndView();
      };

  @Test
  void requestThatDoesNotFailIsLeftAlone() throws Exception {
    new ProblemTranslationFilter(rendering).doFilter(request, response, (req, res) -> {});

    assertThat(handedOver).isEmpty();
  }

  @Test
  void runtimeFailureIsHandedToTheResolverAndDoesNotPropagate() throws Exception {
    IllegalStateException failure = new IllegalStateException("filter failed");

    new ProblemTranslationFilter(rendering).doFilter(request, response, failing(failure));

    assertThat(handedOver).containsExactly(failure);
  }

  /** The dispatcher servlet wraps what it could not handle; the cause is what gets classified. */
  @Test
  void wrappedFailureIsUnwrappedBeforeItIsClassified() throws Exception {
    IllegalStateException cause = new IllegalStateException("root cause");
    ServletException wrapper = new ServletException("outer", new ServletException("inner", cause));

    new ProblemTranslationFilter(rendering).doFilter(request, response, failing(wrapper));

    assertThat(handedOver).containsExactly(cause);
  }

  /** Content buffered before the failure must not precede the error document in the body. */
  @Test
  void contentBufferedBeforeTheFailureIsDiscarded() throws Exception {
    FilterChain writesThenFails =
        (req, res) -> {
          res.getWriter().write("partial content");
          throw new IllegalStateException("failed after writing");
        };

    new ProblemTranslationFilter(rendering).doFilter(request, response, writesThenFails);

    assertThat(response.getContentAsString()).isEmpty();
  }

  /**
   * A filter that refuses before the security chains leaves an answer no chain gave headers to.
   * What a chain did write stays: a second policy would be enforced together with the first.
   */
  @Test
  void securityHeadersNoChainWroteAreAddedAndTheOthersKept() throws Exception {
    FilterChain refusedInsideAChain =
        (req, res) -> {
          ((HttpServletResponse) res).setHeader("Content-Security-Policy", "policy of the chain");
          throw new IllegalStateException("refused");
        };

    new ProblemTranslationFilter(rendering).doFilter(request, response, refusedInsideAChain);

    assertThat(response.getHeaders("Content-Security-Policy"))
        .containsExactly("policy of the chain");
    ApiResponseHeaders.outsideTheSecurityChains()
        .forEach((name, value) -> {
          if (!"Content-Security-Policy".equals(name)) {
            assertThat(response.getHeaders(name)).as(name).containsExactly(value);
          }
        });
  }

  /** Nothing can be rewritten once the status line is on the wire; the container must decide. */
  @Test
  void failureAfterTheResponseIsCommittedPropagatesUnchanged() {
    IllegalStateException failure = new IllegalStateException("failed while streaming");
    response.setCommitted(true);

    assertThatThrownBy(() ->
            new ProblemTranslationFilter(rendering).doFilter(request, response, failing(failure)))
        .isSameAs(failure);
    assertThat(handedOver).isEmpty();
  }

  @Test
  void failureNoHandlerRenderedPropagatesUnchanged() {
    HandlerExceptionResolver notRendering = (req, res, handler, failure) -> null;
    IllegalStateException failure = new IllegalStateException("nobody handles this");

    assertThatThrownBy(() ->
            new ProblemTranslationFilter(notRendering)
                .doFilter(request, response, failing(failure)))
        .isSameAs(failure);
  }

  /**
   * An I/O failure in the chain almost always means the client closed the connection. Rendering an
   * error for nobody would only log a server error that never happened.
   */
  @Test
  void ioFailureIsNotTranslated() {
    IOException disconnected = new IOException("Broken pipe");

    assertThatThrownBy(() ->
            new ProblemTranslationFilter(rendering)
                .doFilter(
                    request,
                    response,
                    (req, res) -> {
                      throw disconnected;
                    }))
        .isSameAs(disconnected);
    assertThat(handedOver).isEmpty();
  }

  /**
   * A {@code java.lang.Error} arrives wrapped by the container and is never an application error.
   */
  @Test
  void errorIsLeftToTheContainer() {
    ServletException wrapper = new ServletException("filter failed", new LinkageError("broken"));

    assertThatThrownBy(() ->
            new ProblemTranslationFilter(rendering).doFilter(request, response, failing(wrapper)))
        .isSameAs(wrapper);
    assertThat(handedOver).isEmpty();
  }

  private static FilterChain failing(Exception failure) {
    return (req, res) -> {
      if (failure instanceof ServletException servletFailure) {
        throw servletFailure;
      }
      throw (RuntimeException) failure;
    };
  }
}
