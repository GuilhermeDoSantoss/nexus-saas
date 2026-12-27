package com.guilhermedosantoss.nexus.bootstrap.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.HttpRequestHandler;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * Answers one page of the interface with its built document.
 *
 * <p>The document is read once, at startup, and kept in memory: it is a few kilobytes, the same for
 * every visitor, and cannot change while the application runs (a new build is a new deployment).
 * Serving it is therefore a memory copy, with no file access per request.
 *
 * <p>Caching: {@code Cache-Control: no-cache} makes the browser ask every time, and the entity tag
 * (a hash of the content) lets the answer be an empty {@code 304} when nothing changed. A page must
 * never be reused without asking: it names the scripts and style sheets of one build, and a stale
 * page after a deployment would load files that no longer match the API. The files it names are the
 * opposite case, immutable and cached for a year ({@link WebFrontendConfiguration}).
 *
 * <p>The security headers are not written here: the security chain of the pages adds them to every
 * answer, including the ones this handler never produces (a refusal by the rate limit).
 */
final class StaticPageHandler implements HttpRequestHandler {

  private static final List<String> ALLOWED_METHODS =
      List.of(HttpMethod.GET.name(), HttpMethod.HEAD.name());

  private static final String CONTENT_TYPE =
      new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8).toString();

  private final byte[] document;
  private final String entityTag;

  /**
   * Creates the handler of one page.
   *
   * @param document the built HTML document, UTF-8; copied, so the caller's array is not retained
   */
  StaticPageHandler(byte[] document) {
    this.document = document.clone();
    this.entityTag = strongEntityTag(this.document);
  }

  /**
   * Writes the page, or {@code 304} when the browser already has this version.
   *
   * @throws HttpRequestMethodNotSupportedException for any method other than GET and HEAD. The
   *     security chain of the pages only lets those two through; this check keeps the handler
   *     correct on its own if a mapping ever reaches it another way
   */
  @Override
  public void handleRequest(HttpServletRequest request, HttpServletResponse response)
      throws IOException, HttpRequestMethodNotSupportedException {
    if (!ALLOWED_METHODS.contains(request.getMethod())) {
      throw new HttpRequestMethodNotSupportedException(request.getMethod(), ALLOWED_METHODS);
    }
    response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noCache().getHeaderValue());
    // Sets the ETag header and, when If-None-Match names this version, the 304 status.
    if (new ServletWebRequest(request, response).checkNotModified(entityTag)) {
      return;
    }
    response.setContentType(CONTENT_TYPE);
    response.setContentLength(document.length);
    if (HttpMethod.GET.matches(request.getMethod())) {
      response.getOutputStream().write(document);
    }
  }

  /**
   * Strong entity tag: the same bytes always give the same tag, on every instance of the
   * application, so a browser revalidates successfully whichever instance answers.
   */
  private static String strongEntityTag(byte[] content) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
      return '"' + HexFormat.of().formatHex(digest, 0, 16) + '"';
    } catch (NoSuchAlgorithmException impossible) {
      // SHA-256 is required of every Java platform implementation.
      throw new IllegalStateException(impossible);
    }
  }
}
