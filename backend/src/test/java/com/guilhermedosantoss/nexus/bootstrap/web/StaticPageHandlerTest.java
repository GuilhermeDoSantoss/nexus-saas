package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;

/**
 * Como uma página é respondida: o documento, o tipo dele e a regra de cache que faz um navegador
 * perguntar de novo depois de toda implantação sem baixar duas vezes uma página que não mudou.
 */
class StaticPageHandlerTest {

  private static final String DOCUMENT = "<!doctype html><title>Página</title>";

  private final StaticPageHandler handler = new StaticPageHandler(bytes(DOCUMENT));

  @Test
  void getAnswersTheDocumentAsUtf8HtmlThatMustBeRevalidated() throws Exception {
    MockHttpServletResponse response = answer(request("GET"));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentType()).isEqualTo("text/html;charset=UTF-8");
    assertThat(response.getContentAsByteArray()).isEqualTo(bytes(DOCUMENT));
    assertThat(response.getContentLength()).isEqualTo(bytes(DOCUMENT).length);
    // no-cache significa "guarde, mas pergunte antes de cada uso"; no-store proibiria o 304 abaixo.
    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
    assertThat(response.getHeader("ETag")).matches("\"[0-9a-f]{32}\"");
  }

  @Test
  void headAnswersTheSameHeadersWithoutTheDocument() throws Exception {
    MockHttpServletResponse response = answer(request("HEAD"));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentType()).isEqualTo("text/html;charset=UTF-8");
    assertThat(response.getContentLength()).isEqualTo(bytes(DOCUMENT).length);
    assertThat(response.getHeader("ETag")).isNotNull();
    assertThat(response.getContentAsByteArray()).isEmpty();
  }

  @Test
  void aBrowserThatAlreadyHasThisVersionGetsAnEmptyNotModified() throws Exception {
    String entityTag = answer(request("GET")).getHeader("ETag");
    MockHttpServletRequest revalidation = request("GET");
    revalidation.addHeader("If-None-Match", entityTag);

    MockHttpServletResponse response = answer(revalidation);

    assertThat(response.getStatus()).isEqualTo(304);
    assertThat(response.getContentAsByteArray()).isEmpty();
    assertThat(response.getHeader("ETag")).isEqualTo(entityTag);
    assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
  }

  @Test
  void aBrowserHoldingAnotherVersionGetsTheCurrentDocument() throws Exception {
    MockHttpServletRequest revalidation = request("GET");
    revalidation.addHeader("If-None-Match", "\"0123456789abcdef0123456789abcdef\"");

    MockHttpServletResponse response = answer(revalidation);

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getContentAsByteArray()).isEqualTo(bytes(DOCUMENT));
  }

  /**
   * A tag é função só do conteúdo, então toda instância da aplicação dá a mesma tag ao mesmo build
   * e outra a qualquer build diferente.
   */
  @Test
  void theEntityTagDependsOnlyOnTheContent() throws Exception {
    String tag = answer(request("GET")).getHeader("ETag");
    MockHttpServletResponse sameContent = new MockHttpServletResponse();
    new StaticPageHandler(bytes(DOCUMENT)).handleRequest(request("GET"), sameContent);
    MockHttpServletResponse otherContent = new MockHttpServletResponse();
    new StaticPageHandler(bytes(DOCUMENT + " ")).handleRequest(request("GET"), otherContent);

    assertThat(sameContent.getHeader("ETag")).isEqualTo(tag);
    assertThat(otherContent.getHeader("ETag")).isNotEqualTo(tag);
  }

  /** Quem responde guarda a própria cópia: quem tem o array original não pode mudar a página. */
  @Test
  void laterChangesToTheCallersArrayDoNotReachVisitors() throws Exception {
    byte[] original = bytes(DOCUMENT);
    StaticPageHandler isolated = new StaticPageHandler(original);
    original[0] = 'X';
    MockHttpServletResponse response = new MockHttpServletResponse();

    isolated.handleRequest(request("GET"), response);

    assertThat(response.getContentAsByteArray()).isEqualTo(bytes(DOCUMENT));
  }

  @ParameterizedTest
  @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE"})
  void anyOtherMethodIsRefusedWithoutWritingAnything(String method) {
    MockHttpServletResponse response = new MockHttpServletResponse();

    assertThatThrownBy(() -> handler.handleRequest(request(method), response))
        .isInstanceOfSatisfying(
            HttpRequestMethodNotSupportedException.class,
            refused -> assertThat(refused.getSupportedMethods()).containsExactly("GET", "HEAD"));
    assertThat(response.getContentAsByteArray()).isEmpty();
    assertThat(response.getHeader("ETag")).isNull();
  }

  private MockHttpServletResponse answer(MockHttpServletRequest request) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    handler.handleRequest(request, response);
    return response;
  }

  private static MockHttpServletRequest request(String method) {
    return new MockHttpServletRequest(method, "/");
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }
}
