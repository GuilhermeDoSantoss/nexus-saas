package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ApiResponseHeaders;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Responde aos erros que o contêiner de servlets comunica por conta própria: um status posto por
 * {@code sendError} (uma requisição recusada pelo firewall HTTP, por exemplo) e as exceções que o
 * {@link ProblemTranslationFilter} deixa passar de propósito ou não consegue ver (um {@code
 * java.lang.Error}, uma falha num filtro que roda antes dele).
 *
 * <p>O contêiner trata esses casos despachando a requisição de novo, com o tipo de dispatch ERROR,
 * para a página de erro. Este controller é essa página. Ele substitui o controller de erro que o
 * Spring Boot registra por padrão, cujo corpo não é um documento de problema.
 *
 * <p>Só se chega a ele por esse dispatch interno: uma requisição de fora para o caminho de erro é
 * uma requisição comum, negada pela cadeia de segurança que recusa todo o resto.
 *
 * <p>Os erros que o contêiner produz antes de escolher a aplicação (um bloco de cabeçalhos acima do
 * limite, uma barra codificada no caminho) nunca chegam a esta página: {@link
 * ContainerProblemReportValve} lhes dá o mesmo formato no nível do contêiner.
 */
@RestController
class ContainerErrorController implements ErrorController {

  private final ProblemDetailFactory problems;
  private final ProblemLogger problemLogger;
  private final ProblemRepresentation representation;

  ContainerErrorController(
      ProblemDetailFactory problems,
      ProblemLogger problemLogger,
      ProblemRepresentation representation) {
    this.problems = problems;
    this.problemLogger = problemLogger;
    this.representation = representation;
  }

  /**
   * Trata o dispatch de ERROR.
   *
   * <p>Quando a causa é uma exceção, ela é lançada de novo para {@link GlobalProblemHandler} a
   * classificar exatamente como faria dentro de um controller: um mapeamento só para os dois
   * caminhos. Quando só o status é conhecido, o problema é montado a partir dele.
   *
   * <p>O mapeamento lê a mesma propriedade que o Spring Boot usa para registrar a página de erro no
   * contêiner, então os dois não podem apontar para caminhos diferentes.
   *
   * @throws Exception a falha original, para o tratador global traduzir
   */
  @RequestMapping("${spring.web.error.path:/error}")
  ResponseEntity<Object> handle(HttpServletRequest request, HttpServletResponse response)
      throws Exception {
    // O firewall HTTP recusa uma requisição antes de uma cadeia ser escolhida, e o filtro que
    // escreve os cabeçalhos de segurança não roda de novo durante este dispatch.
    ApiResponseHeaders.addMissingTo(response);
    Throwable failure = (Throwable) request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
    while (failure instanceof ServletException wrapper && wrapper.getCause() != null) {
      // Filtros comunicam falhas embrulhadas pelo contêiner; o que precisa ser classificado é a
      // causa.
      failure = wrapper.getCause();
    }
    if (failure instanceof Exception exception) {
      throw exception;
    }

    // Nenhuma exceção, ou um java.lang.Error: este não é lançado de novo porque uma falha durante o
    // dispatch de ERROR deixa quem chama com uma resposta vazia.
    ProblemDetail problem = problems.forStatus(statusOf(request, failure), request);
    problemLogger.record(problem, request, failure);
    return representation.of(problem, HttpHeaders.EMPTY, request);
  }

  private static HttpStatusCode statusOf(HttpServletRequest request, Throwable failure) {
    Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    if (failure == null && status instanceof Integer code && code >= 400 && code <= 599) {
      return HttpStatusCode.valueOf(code);
    }
    return HttpStatus.INTERNAL_SERVER_ERROR;
  }
}
