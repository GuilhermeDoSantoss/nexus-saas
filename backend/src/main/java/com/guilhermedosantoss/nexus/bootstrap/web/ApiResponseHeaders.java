package com.guilhermedosantoss.nexus.bootstrap.web;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Security headers of every answer of this application that is not a page: JSON documents,
 * redirects and errors. The pages of the interface and the files they load have a policy of their
 * own ({@link PageResponseHeaders}).
 *
 * <p>The security chains write them on every response they handle ({@code
 * HttpSecurityConfiguration} declares the policies below through the framework's header writers,
 * which also add {@code X-Content-Type-Options}, {@code X-Frame-Options} and {@code
 * Cache-Control}). A response the servlet container writes on its own, before any chain runs (a
 * request it refuses while reading it), gets the complete set from {@link
 * #outsideTheSecurityChains()}, so no answer of the application leaves without them. An integration
 * test compares both sets on real responses.
 */
public final class ApiResponseHeaders {

  /**
   * Nothing may load, run, frame or submit from these responses, so one a browser is tricked into
   * rendering as HTML still executes nothing.
   */
  public static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

  /** No address of this application, which can carry an organization id, leaks to another site. */
  public static final String REFERRER_POLICY = "no-referrer";

  /** Another site cannot load these documents as a resource of its own page. */
  public static final String CROSS_ORIGIN_RESOURCE_POLICY = "same-origin";

  private ApiResponseHeaders() {}

  /**
   * The headers a response written outside the security chains must carry: the three policies above
   * plus the values the framework's default header writers put on every chain's response.
   *
   * @return header name to value, in a stable order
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
