package com.guilhermedosantoss.nexus.bootstrap.web;

/**
 * The documents a person sees when an address they opened in the browser cannot be answered, as a
 * closed catalog. They have no address of their own: they are the body of a refusal, never a page
 * someone can open, so they are not part of {@link StaticPage}.
 *
 * <p>Few and general on purpose. The security chains refuse without saying why (an unknown address
 * and a protected one get the same answer), and a document per reason would undo that. Each one
 * says what the person can do next, which is the only difference that matters to them.
 *
 * <p>They carry no script and nothing about the request but its correlation id, which the person
 * gives to support and which finds the occurrence in the log ({@link ErrorPages}). The address, the
 * parameters and the reason of the refusal are never written into them.
 */
public enum ErrorPage {

  /** The address leads nowhere this person can open. Offers the way back to the product. */
  NOT_FOUND("not-found.html"),

  /** A sign-in that did not finish, or a session that ended. Offers a new sign-in. */
  SIGN_IN_FAILED("sign-in-failed.html"),

  /** The application cannot answer now: too many requests, a dependency out, a defect. */
  UNAVAILABLE("unavailable.html");

  private final String file;

  ErrorPage(String file) {
    this.file = file;
  }

  /**
   * Name of the built document, relative to the root of the built interface.
   *
   * @return the file name
   */
  String file() {
    return file;
  }
}
