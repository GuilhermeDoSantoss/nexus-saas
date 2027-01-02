package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Quem recebe uma página no lugar do problema em JSON. A regra protege dois grupos de uma vez: as
 * pessoas, que não devem ver JSON, e todo programa escrito sobre o contrato JSON, que não pode
 * começar a receber HTML porque nunca disse o que queria.
 */
class BrowserNavigationTest {

  /** O que os navegadores enviam quando uma pessoa abre um endereço, capturado de cada motor. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        // Chromium
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,"
            + "*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
        // Firefox e Safari
        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "text/html",
        "TEXT/HTML",
        "text/html;charset=utf-8",
        "*/*, text/html",
        "application/json;q=0.5, text/html;q=0.9",
        // O cliente HTTP de versões antigas do Java, que pede HTML sem ninguém mandar: o único
        // programa conhecido que recebe uma página, e só fora das APIs (ProblemRepresentationTest).
        "text/html, image/gif, image/jpeg, *; q=.2, */*; q=.2"
      })
  void aBrowserOpeningAnAddressAsksForADocument(String accept) {
    assertThat(BrowserNavigation.asksForADocument(request("GET", accept))).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "*/*",
        "text/*",
        "application/json",
        "application/problem+json",
        "application/json, application/problem+json, */*",
        // Escrito primeiro, com a mesma qualidade: o cliente o prefere.
        "application/json, text/html",
        "text/html;q=0.5, application/json",
        // Uma qualidade zero recusa o tipo.
        "text/html;q=0",
        // O que um navegador envia para os arquivos de uma página.
        "text/css,*/*;q=0.1",
        "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8",
        "not a media type",
        "text/html, not a media type",
        ""
      })
  void anyOtherPreferenceIsNotAPersonOpeningAnAddress(String accept) {
    assertThat(BrowserNavigation.asksForADocument(request("GET", accept))).isFalse();
  }

  @Test
  void aRequestWithoutAnAcceptHeaderNamedNoFormat() {
    assertThat(BrowserNavigation.asksForADocument(new MockHttpServletRequest("GET", "/any")))
        .isFalse();
  }

  /** A RFC 9110 deixa uma lista ser dividida em vários campos de mesmo nome. */
  @Test
  void theHeaderMayBeSplitOverSeveralFields() {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/any");
    request.addHeader("Accept", "application/json;q=0.2");
    request.addHeader("Accept", "text/html");

    assertThat(BrowserNavigation.asksForADocument(request)).isTrue();
  }

  @Test
  void onlyAReadCanBeANavigation() {
    assertThat(BrowserNavigation.asksForADocument(request("HEAD", "text/html"))).isTrue();
    for (String method : new String[] {"POST", "PUT", "PATCH", "DELETE", "OPTIONS"}) {
      assertThat(BrowserNavigation.asksForADocument(request(method, "text/html")))
          .as(method)
          .isFalse();
    }
  }

  /**
   * Enquanto o contêiner monta um erro, a requisição diz {@code GET}, seja o que for que foi
   * enviado. O método que conta é o do cliente.
   */
  @Test
  void aRefusedChangeIsNotANavigationDuringTheErrorDispatch() {
    MockHttpServletRequest request = request("GET", "text/html");
    request.setAttribute(RequestDispatcher.ERROR_METHOD, "DELETE");

    assertThat(BrowserNavigation.asksForADocument(request)).isFalse();
  }

  private static MockHttpServletRequest request(String method, String accept) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, "/any");
    request.addHeader("Accept", accept);
    return request;
  }
}
