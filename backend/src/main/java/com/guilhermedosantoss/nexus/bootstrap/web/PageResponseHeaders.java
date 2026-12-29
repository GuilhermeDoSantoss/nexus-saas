package com.guilhermedosantoss.nexus.bootstrap.web;

import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;

/**
 * Security headers of the pages and of the files they load, where they differ from the ones of the
 * JSON answers ({@link ApiResponseHeaders}).
 */
public final class PageResponseHeaders {

  /**
   * What a page may load and do. Everything not listed is refused ({@code default-src 'none'}):
   *
   * <ul>
   *   <li>{@code script-src 'self'}: scripts are files of this origin. No inline script, no {@code
   *       eval}, no other site: markup injected into a page cannot execute;
   *   <li>{@code style-src 'self'}: the same for style sheets; no {@code style} attribute;
   *   <li>{@code img-src 'self' data:}: {@code data:} is for the small images the component library
   *       embeds in its style sheet (select arrow, check mark, close button). An image cannot run
   *       script;
   *   <li>{@code font-src 'self'}: the typeface ships with the application;
   *   <li>{@code connect-src 'self'}: a page talks to this backend only;
   *   <li>{@code frame-ancestors 'none'}: a page cannot be framed (clickjacking);
   *   <li>{@code base-uri 'none'}: no {@code <base>} element can redirect relative addresses;
   *   <li>{@code form-action 'none'}: no form navigates. Forms are sent by script, so what a person
   *       typed never ends up in an address, in the history or in a log.
   * </ul>
   *
   * <p>No {@code unsafe-inline}, no {@code unsafe-eval}, no wildcard and no other origin. A page
   * that needs more (the checkout, with the payment provider's script) gets a policy of its own on
   * its own route; this one is never widened (GOV-20).
   *
   * <p>The frontend's development server sends the same text ({@code
   * frontend/content-security-policy.js}), so pages are written and tested under it; {@code
   * PageContentSecurityPolicyTest} fails the build when the two differ.
   */
  public static final String CONTENT_SECURITY_POLICY =
      "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; "
          + "font-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; "
          + "form-action 'none'";

  /** Media type of every document of the interface, declared with its encoding. */
  public static final MediaType CONTENT_TYPE =
      new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

  private PageResponseHeaders() {}
}
