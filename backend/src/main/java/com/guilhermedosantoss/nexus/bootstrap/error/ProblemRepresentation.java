package com.guilhermedosantoss.nexus.bootstrap.error;

import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPage;
import com.guilhermedosantoss.nexus.bootstrap.web.ErrorPages;
import com.guilhermedosantoss.nexus.bootstrap.web.PageResponseHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;

/**
 * Último passo de toda resposta de erro da aplicação: o problema já existe, foi classificado e
 * registrado, e esta classe decide em que formato ele sai ({@code WEB-10}). O único erro que não
 * passa por aqui é o da requisição que o contêiner de servlets recusa enquanto lê, sempre
 * respondido em JSON ({@link ContainerProblemReportValve}).
 *
 * <p>Um programa recebe o documento JSON do contrato (RFC 9457). Quem abriu um endereço no
 * navegador recebe uma página da interface, porque um JSON cru não diz nem o que houve nem o que
 * fazer em seguida. <strong>Só o formato é negociado.</strong> O status, os cabeçalhos ({@code
 * Retry-After}, {@code Allow}, o identificador de correlação), o registro de log e a métrica são os
 * mesmos nos dois casos, então pedir HTML não abranda, não esconde nem distingue uma recusa.
 *
 * <p>As APIs e os endpoints operacionais respondem sempre JSON, até a um navegador: o contrato
 * deles publica um só formato de erro, e quem digita um endereço deles está inspecionando a API e
 * quer ver exatamente isso.
 *
 * <p>A página leva a política de conteúdo dos documentos, escrita aqui porque a cadeia que recusou
 * a requisição pode ser uma das que respondem JSON, cuja política proibiria à página a própria
 * folha de estilo. A resposta sai só com esta política, venha qual vier primeiro: os escritores de
 * cabeçalho das cadeias só preenchem o que falta, e um cabeçalho já escrito é substituído pelo da
 * resposta. Duas políticas seriam impostas juntas. Nenhum {@code Vary} é enviado: um erro nunca é
 * guardado ({@code no-store}).
 */
@Component
class ProblemRepresentation {

  /** Endereços chamados por programas, cada um com tudo o que está abaixo dele. */
  private static final List<String> JSON_ONLY = List.of("/app/", "/api/", "/actuator/");

  /** Para onde o provedor de identidade devolve o navegador no fim de uma entrada. */
  private static final String SIGN_IN_RETURN = "/login/oauth2/code/";

  private final ErrorPages pages;

  ProblemRepresentation(ErrorPages pages) {
    this.pages = pages;
  }

  /**
   * Monta a resposta que leva um problema.
   *
   * @param problem o que aconteceu, como é publicado
   * @param headers cabeçalhos que a falha acrescenta à resposta
   * @param request a requisição que está sendo respondida
   * @return o próprio problema, ou a página que o representa, com o status do problema
   */
  ResponseEntity<Object> of(
      ProblemDetail problem, HttpHeaders headers, HttpServletRequest request) {
    ResponseEntity.BodyBuilder answer = ResponseEntity.status(problem.getStatus()).headers(headers);
    String path = pathOf(problem);
    // A barra faz de "/api" um destes endereços e deixa "/apiary" de fora.
    if (JSON_ONLY.stream().anyMatch((path + "/")::startsWith)
        || !BrowserNavigation.asksForADocument(request)) {
      return answer.body(problem);
    }
    return answer
        .contentType(PageResponseHeaders.CONTENT_TYPE)
        .header("Content-Security-Policy", PageResponseHeaders.CONTENT_SECURITY_POLICY)
        .body(pages.document(pageFor(problem, path), supportCodeOf(problem)));
  }

  /**
   * A página de um problema: o que a pessoa pode fazer em seguida, não o que deu errado por dentro.
   *
   * <p>A ordem importa. O excesso de requisições é perguntado primeiro porque não diz nada sobre o
   * endereço, e abrir o mesmo um pouco depois funciona, inclusive a volta de uma entrada: ela foi
   * recusada antes de ser processada. Qualquer outra falha dessa volta é uma entrada a recomeçar,
   * mesmo com o provedor de identidade fora do ar, porque a entrada pendente já foi gasta.
   */
  private static ErrorPage pageFor(ProblemDetail problem, String path) {
    if (problem.getStatus() == HttpStatus.TOO_MANY_REQUESTS.value()) {
      return ErrorPage.UNAVAILABLE;
    }
    if (path.startsWith(SIGN_IN_RETURN)
        || PlatformError.SESSION_EXPIRED
            .code()
            .value()
            .equals(member(problem, ProblemDetailFactory.CODE))) {
      return ErrorPage.SIGN_IN_FAILED;
    }
    return HttpStatusCode.valueOf(problem.getStatus()).is5xxServerError()
        ? ErrorPage.UNAVAILABLE
        : ErrorPage.NOT_FOUND;
  }

  /**
   * O caminho que o problema informa. É lido do problema, e não da requisição, porque durante o
   * dispatch de ERROR do contêiner a requisição é a da página de erro.
   */
  private static String pathOf(ProblemDetail problem) {
    URI instance = problem.getInstance();
    return instance == null || instance.getPath() == null ? "" : instance.getPath();
  }

  /**
   * O que a pessoa lê para o suporte; um traço no caso que nenhuma requisição alcança, o de uma sem
   * identificador.
   */
  private static String supportCodeOf(ProblemDetail problem) {
    Object correlationId = member(problem, ProblemDetailFactory.CORRELATION_ID);
    return correlationId == null ? "-" : correlationId.toString();
  }

  private static Object member(ProblemDetail problem, String name) {
    Map<String, Object> properties = problem.getProperties();
    return properties == null ? null : properties.get(name);
  }
}
