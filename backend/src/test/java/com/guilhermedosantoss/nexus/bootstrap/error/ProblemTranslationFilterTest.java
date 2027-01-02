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
 * As decisões do filtro que traduz falhas levantadas antes dos controllers: o que ele entrega a
 * quem resolve exceções e, tão importante quanto, o que tem de deixar para o contêiner de servlets.
 *
 * <p>A própria resposta (status, corpo, uma única entrada de log correlacionada) está provada por
 * HTTP em {@code ProblemDetailsIntegrationTest} e {@code IdentityProviderOutageIntegrationTest}.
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

  /** O servlet de despacho envolve o que não soube tratar; o que se classifica é a causa. */
  @Test
  void wrappedFailureIsUnwrappedBeforeItIsClassified() throws Exception {
    IllegalStateException cause = new IllegalStateException("root cause");
    ServletException wrapper = new ServletException("outer", new ServletException("inner", cause));

    new ProblemTranslationFilter(rendering).doFilter(request, response, failing(wrapper));

    assertThat(handedOver).containsExactly(cause);
  }

  /** O conteúdo acumulado antes da falha não pode vir antes do documento de erro no corpo. */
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
   * Um filtro que recusa antes das cadeias de segurança deixa uma resposta a que nenhuma delas deu
   * cabeçalhos. O que uma cadeia escreveu fica: uma segunda política seria imposta junto com a
   * primeira.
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

  /** Nada pode ser reescrito depois que a linha de status saiu; quem decide é o contêiner. */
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
   * Uma falha de E/S na cadeia quase sempre significa que o cliente fechou a conexão. Montar um
   * erro para ninguém só registraria um erro do servidor que nunca aconteceu.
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

  /** Um {@code java.lang.Error} chega envolvido pelo contêiner e nunca é um erro da aplicação. */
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
