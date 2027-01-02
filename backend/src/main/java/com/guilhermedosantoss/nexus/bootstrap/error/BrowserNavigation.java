package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

/**
 * Distingue uma pessoa que abre um endereço no navegador de um programa que chama a aplicação.
 *
 * <p>O sinal é o que a própria requisição diz querer. Um navegador pede {@code text/html} em
 * primeiro lugar quando abre um endereço; os scripts da interface pedem {@code application/json}, e
 * ferramentas como o curl, as sondas de saúde e a maioria das bibliotecas HTTP pedem qualquer coisa
 * ({@code *}{@code /*}). Só uma preferência explícita conta, então todo cliente que nunca citou
 * HTML continua recebendo o problema em JSON para o qual foi escrito. A exceção conhecida é a
 * biblioteca que pede HTML sem ninguém mandar, como faz o cliente HTTP de versões antigas do Java:
 * fora das APIs, ela também recebe uma página, com o mesmo status. As APIs lhe respondem em JSON
 * ({@link ProblemRepresentation}).
 *
 * <p>Nem o {@code User-Agent} nem a sessão são lidos: o primeiro é um palpite, e a segunda diz quem
 * pergunta, não o que consegue ler. A resposta decide só o formato de uma recusa, nunca se a
 * requisição é recusada, então quem mente sobre isso não ganha nada.
 */
final class BrowserNavigation {

  private BrowserNavigation() {}

  /**
   * Verdadeiro quando a requisição pede um documento HTML antes de qualquer outro tipo nomeado.
   *
   * @param request a requisição que está sendo respondida, em qualquer dispatch
   * @return falso em qualquer método que não seja {@code GET} ou {@code HEAD}, numa requisição que
   *     não nomeia tipo ou prefere outro, e num cabeçalho {@code Accept} que não pode ser lido
   */
  static boolean asksForADocument(HttpServletRequest request) {
    String method = OriginalRequest.methodOf(request);
    if (!HttpMethod.GET.matches(method) && !HttpMethod.HEAD.matches(method)) {
      return false;
    }
    MediaType preferred = null;
    for (MediaType accepted : acceptedBy(request)) {
      // "Qualquer coisa" não nomeia tipo nenhum: é o que um cliente envia quando não pensou no
      // assunto.
      if (accepted.isWildcardType() || accepted.isWildcardSubtype()) {
        continue;
      }
      // Vence o primeiro dos tipos de maior qualidade, na ordem em que o cliente os escreveu.
      if (preferred == null || accepted.getQualityValue() > preferred.getQualityValue()) {
        preferred = accepted;
      }
    }
    // Qualidade zero é uma recusa do tipo (RFC 9110, seção 12.4.2), não uma preferência.
    return preferred != null
        && preferred.getQualityValue() > 0
        && preferred.equalsTypeAndSubtype(MediaType.TEXT_HTML);
  }

  private static List<MediaType> acceptedBy(HttpServletRequest request) {
    try {
      return MediaType.parseMediaTypes(Collections.list(request.getHeaders(HttpHeaders.ACCEPT)));
    } catch (InvalidMediaTypeException unreadable) {
      return List.of();
    }
  }
}
