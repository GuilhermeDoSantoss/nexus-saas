package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;

/**
 * Tells a person opening an address in a browser from a program calling the application.
 *
 * <p>The sign is what the request itself says it wants. A browser asks for {@code text/html} first
 * when it opens an address; the scripts of the interface ask for {@code application/json}, and
 * tools such as curl, health probes and most HTTP libraries ask for anything ({@code *}{@code /*}).
 * Only an explicit preference counts, so every client that never mentioned HTML keeps getting the
 * JSON problem it was written against. The known exception is a library that asks for HTML without
 * being told to, as the HTTP client of old Java runtimes does: outside the APIs it receives a page
 * too, with the same status. The APIs answer it in JSON ({@link ProblemRepresentation}).
 *
 * <p>Neither the {@code User-Agent} nor the session is read: the first is a guess, and the second
 * says who is asking, not what they can read. The answer decides only the format of a refusal,
 * never whether the request is refused, so a request that lies about it gains nothing.
 */
final class BrowserNavigation {

  private BrowserNavigation() {}

  /**
   * True when the request asks for an HTML document before any other named type.
   *
   * @param request the request being answered, on any dispatch
   * @return false for any method other than {@code GET} and {@code HEAD}, for a request that names
   *     no type or prefers another one, and for an {@code Accept} header that cannot be read
   */
  static boolean asksForADocument(HttpServletRequest request) {
    String method = OriginalRequest.methodOf(request);
    if (!HttpMethod.GET.matches(method) && !HttpMethod.HEAD.matches(method)) {
      return false;
    }
    MediaType preferred = null;
    for (MediaType accepted : acceptedBy(request)) {
      // "Anything" names no type: it is what a client sends when it did not think about it.
      if (accepted.isWildcardType() || accepted.isWildcardSubtype()) {
        continue;
      }
      // The first of the types with the highest quality wins, the order the client wrote them in.
      if (preferred == null || accepted.getQualityValue() > preferred.getQualityValue()) {
        preferred = accepted;
      }
    }
    // A quality of zero is a refusal of the type (RFC 9110, section 12.4.2), not a preference.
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
