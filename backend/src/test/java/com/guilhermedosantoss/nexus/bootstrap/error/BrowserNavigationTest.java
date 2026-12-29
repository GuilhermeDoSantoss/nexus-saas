package com.guilhermedosantoss.nexus.bootstrap.error;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Who receives a page instead of the JSON problem. The rule protects two groups at once: people,
 * who should not be shown JSON, and every program written against the JSON contract, which must not
 * start receiving HTML because it never said what it wanted.
 */
class BrowserNavigationTest {

  /** What browsers send when a person opens an address, as captured from each engine. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        // Chromium
        "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,"
            + "*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
        // Firefox and Safari
        "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "text/html",
        "TEXT/HTML",
        "text/html;charset=utf-8",
        "*/*, text/html",
        "application/json;q=0.5, text/html;q=0.9",
        // The HTTP client of old Java runtimes, which asks for HTML unprompted: the one known
        // program that receives a page, and only outside the APIs (ProblemRepresentationTest).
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
        // Written first at the same quality: the client prefers it.
        "application/json, text/html",
        "text/html;q=0.5, application/json",
        // A quality of zero refuses the type.
        "text/html;q=0",
        // What a browser sends for the files of a page.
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

  /** RFC 9110 lets a list be split over several fields with the same name. */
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
   * While the container renders an error the request says {@code GET}, whatever was sent. The
   * method that counts is the one of the client.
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
