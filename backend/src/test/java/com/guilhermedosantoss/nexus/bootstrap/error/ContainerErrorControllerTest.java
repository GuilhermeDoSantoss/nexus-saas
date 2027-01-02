package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * O que a página de erro faz com cada coisa que o contêiner de servlets pode lhe relatar.
 *
 * <p>As falhas de filtros normalmente nunca chegam aqui, porque {@code ProblemTranslationFilter} as
 * responde antes. O ramo da exceção é a alternativa para o que esse filtro deixa passar, e é fixado
 * aqui porque nenhum teste HTTP chega mais a ele.
 */
class ContainerErrorControllerTest {

  private final ContainerErrorController controller =
      new ContainerErrorController(
          new ProblemDetailFactory(),
          new ProblemLogger(new io.micrometer.core.instrument.simple.SimpleMeterRegistry()),
          new ProblemRepresentation(new ErrorPages(file -> new byte[0])));
  private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");

  /**
   * A exceção é lançada de novo, sem o invólucro, para o tratador global classificá-la pelas mesmas
   * regras que aplica aos controllers.
   */
  @Test
  void exceptionReportedByTheContainerIsRethrownUnwrapped() {
    IllegalStateException cause = new IllegalStateException("root cause");
    request.setAttribute(
        RequestDispatcher.ERROR_EXCEPTION, new ServletException("wrapped by the container", cause));

    assertThatThrownBy(() -> controller.handle(request, new MockHttpServletResponse()))
        .isSameAs(cause);
  }

  @Test
  void bareStatusIsRenderedFromTheStatus() throws Exception {
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);
    request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/refused");

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(400);
    assertThat(problemOf(response).getProperties()).containsEntry("code", "request.rejected");
    assertThat(problemOf(response).getInstance()).hasToString("/api/v1/refused");
  }

  /**
   * Um {@code java.lang.Error} não é lançado de novo: uma falha levantada durante o despacho ERROR
   * deixaria quem chama com uma resposta vazia. Seja qual for o status que o contêiner propôs, é um
   * 500.
   */
  @Test
  void errorIsRenderedAsAnInternalErrorWithoutBeingRethrown() throws Exception {
    request.setAttribute(
        RequestDispatcher.ERROR_EXCEPTION, new ServletException(new LinkageError("broken")));
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 400);

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
    assertThat(problemOf(response).getProperties())
        .containsEntry("code", "platform.internal_error");
  }

  /** Um status fora da faixa de erro é uma incoerência do contêiner, e não algo a repetir. */
  @Test
  void implausibleStatusIsAnInternalError() throws Exception {
    request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 200);

    ResponseEntity<Object> response = controller.handle(request, new MockHttpServletResponse());

    assertThat(response.getStatusCode().value()).isEqualTo(500);
  }

  private static ProblemDetail problemOf(ResponseEntity<Object> response) {
    return (ProblemDetail) response.getBody();
  }
}
