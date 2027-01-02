package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * O que o cliente enviou, em oposição ao que a requisição diz enquanto um erro é montado.
 *
 * <p>Quando o contêiner de servlets monta um erro, ele despacha a requisição de novo, para a página
 * de erro: o caminho passa a ser o dessa página, e o método passa a ser {@code GET}, seja o que for
 * que tenha sido enviado. Código que os lesse direto informaria o endereço errado, registraria o
 * método errado e tomaria um {@code DELETE} recusado por uma pessoa abrindo um endereço. A
 * especificação de Servlet guarda os valores originais em atributos da requisição, que só existem
 * durante esse dispatch.
 */
final class OriginalRequest {

  private OriginalRequest() {}

  /**
   * O método que o cliente usou.
   *
   * @param request a requisição que está sendo respondida, em qualquer dispatch
   * @return o método, como foi enviado
   */
  static String methodOf(HttpServletRequest request) {
    return original(request, RequestDispatcher.ERROR_METHOD, request.getMethod());
  }

  /**
   * O caminho que o cliente pediu, sem a query string.
   *
   * @param request a requisição que está sendo respondida, em qualquer dispatch
   * @return o caminho, sem decodificar; {@code null} numa requisição que o contêiner recusou antes
   *     de conseguir ler a primeira linha
   */
  static String pathOf(HttpServletRequest request) {
    return original(request, RequestDispatcher.ERROR_REQUEST_URI, request.getRequestURI());
  }

  private static String original(HttpServletRequest request, String attribute, String current) {
    return request.getAttribute(attribute) instanceof String sent ? sent : current;
  }
}
