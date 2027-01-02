package com.guilhermedosantoss.nexus.bootstrap.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.HttpRequestHandler;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Responde a uma página da interface com o documento que o build produziu.
 *
 * <p>O documento é lido uma vez, na subida, e fica em memória: são poucos kilobytes, iguais para
 * todo visitante, e ele não muda enquanto a aplicação roda (um build novo é uma implantação nova).
 * Servi-lo é, portanto, uma cópia de memória, sem acesso a arquivo por requisição.
 *
 * <p>Cache: {@code Cache-Control: no-cache} faz o navegador perguntar sempre, e a entity tag (um
 * hash do conteúdo) permite responder um {@code 304} vazio quando nada mudou. Uma página nunca pode
 * ser reaproveitada sem perguntar: ela cita os scripts e as folhas de estilo de um build, e uma
 * página velha depois de uma implantação carregaria arquivos que já não combinam com a API. Com os
 * arquivos citados é o contrário: são imutáveis e ficam em cache por um ano ({@link
 * WebFrontendConfiguration}).
 *
 * <p>Os cabeçalhos de segurança não são escritos aqui: a cadeia de segurança das páginas os
 * acrescenta a toda resposta, inclusive às que este handler nunca produz (uma recusa pelo limite de
 * frequência).
 */
final class StaticPageHandler implements HttpRequestHandler {

  private static final List<String> ALLOWED_METHODS =
      List.of(HttpMethod.GET.name(), HttpMethod.HEAD.name());

  private final byte[] document;
  private final String entityTag;

  /**
   * Cria o handler de uma página.
   *
   * @param document o documento HTML do build, em UTF-8; é copiado, então o array de quem chama não
   *     fica retido
   */
  StaticPageHandler(byte[] document) {
    this.document = document.clone();
    this.entityTag = strongEntityTag(this.document);
  }

  /**
   * Escreve a página, ou {@code 304} quando o navegador já tem esta versão.
   *
   * @throws HttpRequestMethodNotSupportedException em qualquer método que não seja GET ou HEAD. A
   *     cadeia de segurança das páginas só deixa passar esses dois; esta conferência mantém o
   *     handler correto sozinho, se um mapeamento um dia o alcançar por outro caminho
   */
  @Override
  public void handleRequest(HttpServletRequest request, HttpServletResponse response)
      throws IOException, HttpRequestMethodNotSupportedException {
    if (!ALLOWED_METHODS.contains(request.getMethod())) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), ALLOWED_METHODS);
    }
    response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noCache().getHeaderValue());
    // Escreve o cabeçalho ETag e, quando If-None-Match cita esta versão, o status 304.
    if (new ServletWebRequest(request, response).checkNotModified(entityTag)) {
      return;
    }
    response.setContentType(PageResponseHeaders.CONTENT_TYPE.toString());
    response.setContentLength(document.length);
    if (HttpMethod.GET.matches(request.getMethod())) {
      response.getOutputStream().write(document);
    }
  }

  /**
   * Entity tag forte: os mesmos bytes dão sempre a mesma tag, em toda instância da aplicação, então
   * a revalidação do navegador funciona seja qual for a instância que responde.
   */
  private static String strongEntityTag(byte[] content) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
      return '"' + HexFormat.of().formatHex(digest, 0, 16) + '"';
    } catch (NoSuchAlgorithmException impossible) {
      // SHA-256 é obrigatório em toda implementação da plataforma Java.
      throw new IllegalStateException(impossible);
    }
  }
}
