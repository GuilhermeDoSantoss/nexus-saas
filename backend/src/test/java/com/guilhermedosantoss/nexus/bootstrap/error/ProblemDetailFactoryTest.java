package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * As regras do documento de erro que dependem da entrada de quem chama ou de um status que o
 * catálogo não lista: o que é repetido em {@code instance} e quais campos um status sem mais nada
 * produz.
 */
class ProblemDetailFactoryTest {

  private final ProblemDetailFactory problems = new ProblemDetailFactory();

  /**
   * O caminho é entrada de quem chama repetida na resposta. Os parâmetros de caminho são onde um
   * contêiner aceita um identificador de sessão, e uma barra dupla no começo transforma o caminho
   * numa referência a outro host.
   */
  @ParameterizedTest
  @CsvSource({
    "/api/v1/projects/42,                         /api/v1/projects/42",
    "/api/v1/projects;jsessionid=SECRET/42,       /api/v1/projects/42",
    "/api/v1/projects/42;v=1;x=SECRET,            /api/v1/projects/42",
    "//attacker.example/api,                      /attacker.example/api",
    "///attacker.example/api;jsessionid=SECRET,   /attacker.example/api"
  })
  void instanceIsThePathReducedToWhatIdentifiesTheResource(String requested, String instance) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", requested);

    ProblemDetail problem = problems.create(PlatformError.ROUTE_NOT_FOUND, request);

    assertThat(problem.getInstance()).hasToString(instance);
  }

  /** No despacho ERROR, o caminho atual é o da página de erro; o original é o relatado. */
  @Test
  void instanceOfAnErrorDispatchIsTheOriginalPathReducedTheSameWay() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
    request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/ok;jsessionid=SECRET");

    ProblemDetail problem = problems.create(PlatformError.REQUEST_REJECTED, request);

    assertThat(problem.getInstance()).hasToString("/api/v1/ok");
  }

  /**
   * Um erro do cliente fora do catálogo mantém o status e usa o tipo padrão da RFC 9457. O tipo e o
   * título são conferidos no objeto de que o JSON é escrito: o framework omite campos sem valor,
   * então um valor que falta aqui é um campo que falta na resposta.
   */
  @ParameterizedTest
  @CsvSource({"429, Too Many Requests", "418, I'm a teapot", "499, Client error"})
  void clientErrorOutsideTheCatalogueUsesTheDefaultTypeWithATitle(int status, String title) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/anything");

    ProblemDetail problem = problems.forStatus(HttpStatusCode.valueOf(status), request);

    assertThat(problem.getStatus()).isEqualTo(status);
    assertThat(problem.getType()).hasToString("about:blank");
    assertThat(problem.getTitle()).isEqualTo(title);
    assertThat(problem.getProperties()).containsEntry("code", "request.rejected");
  }

  /** Um erro desconhecido do servidor nunca pode ser mais específico do que "erro interno". */
  @Test
  void serverErrorOutsideTheCatalogueIsAnInternalError() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/anything");

    ProblemDetail problem = problems.forStatus(HttpStatusCode.valueOf(507), request);

    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getType()).hasToString("/problems/internal-error");
    assertThat(problem.getProperties()).containsEntry("code", "platform.internal_error");
  }
}
