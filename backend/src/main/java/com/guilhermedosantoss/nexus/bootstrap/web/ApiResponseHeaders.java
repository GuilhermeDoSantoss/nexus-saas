package com.guilhermedosantoss.nexus.bootstrap.web;

import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cabeçalhos de segurança de toda resposta desta aplicação que não é uma página: documentos JSON,
 * redirecionamentos e erros. As páginas da interface e os arquivos que elas carregam têm política
 * própria ({@link PageResponseHeaders}).
 *
 * <p>As cadeias de segurança os escrevem em toda resposta que tratam ({@code
 * HttpSecurityConfiguration} declara as políticas abaixo pelos escritores de cabeçalho do
 * framework, que também acrescentam {@code X-Content-Type-Options}, {@code X-Frame-Options} e
 * {@code Cache-Control}). Três recusas acontecem antes de qualquer cadeia e recebem o conjunto
 * completo de {@link #outsideTheSecurityChains()}: a requisição que o contêiner de servlets recusa
 * enquanto lê, a que declara um corpo acima do limite e a que o firewall HTTP recusa antes de uma
 * cadeia ser escolhida. Assim, nenhuma resposta da aplicação sai sem eles; testes de integração
 * comparam os conjuntos em respostas reais.
 */
public final class ApiResponseHeaders {

  /**
   * Nada pode ser carregado, executado, emoldurado ou enviado a partir destas respostas: se um
   * navegador for levado a mostrar uma delas como HTML, ela ainda não executa nada.
   */
  public static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

  /**
   * Nenhum endereço desta aplicação, que pode trazer o identificador de uma organização, vaza para
   * outro site.
   */
  public static final String REFERRER_POLICY = "no-referrer";

  /** Outro site não consegue carregar estes documentos como recurso da página dele. */
  public static final String CROSS_ORIGIN_RESOURCE_POLICY = "same-origin";

  private ApiResponseHeaders() {}

  /**
   * Dá a uma resposta de erro os cabeçalhos que nenhuma cadeia escreveu. O que uma cadeia escreveu
   * é mantido: a requisição falhou dentro dela, sob a política dela.
   *
   * <p>É chamado onde começa a montagem do erro, nos dois caminhos que levam a ela, e não em cada
   * filtro que pode recusar uma requisição: um filtro acrescentado amanhã fica coberto sem saber
   * disto.
   *
   * @param response a resposta, ainda não enviada
   */
  public static void addMissingTo(HttpServletResponse response) {
    outsideTheSecurityChains()
        .forEach((name, value) -> {
          if (!response.containsHeader(name)) {
            response.setHeader(name, value);
          }
        });
  }

  /**
   * Os cabeçalhos que uma resposta escrita fora das cadeias de segurança tem de levar: as três
   * políticas acima e os valores que os escritores padrão do framework põem na resposta de toda
   * cadeia.
   *
   * @return do nome do cabeçalho ao valor, em ordem estável
   */
  public static Map<String, String> outsideTheSecurityChains() {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put("Content-Security-Policy", CONTENT_SECURITY_POLICY);
    headers.put("Referrer-Policy", REFERRER_POLICY);
    headers.put("Cross-Origin-Resource-Policy", CROSS_ORIGIN_RESOURCE_POLICY);
    headers.put("X-Content-Type-Options", "nosniff");
    headers.put("X-Frame-Options", "DENY");
    headers.put("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate");
    headers.put("Pragma", "no-cache");
    headers.put("Expires", "0");
    return Map.copyOf(headers);
  }
}
