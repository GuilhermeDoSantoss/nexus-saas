package com.guilhermedosantoss.nexus.bootstrap.web;

/**
 * The pages of the interface, as a closed catalog: the address a browser asks for and the built
 * document that answers it.
 *
 * <p>Only what is listed here is served as a page. The interface is a set of HTML documents built
 * by the frontend project (ADR-010, one document per screen), and this application delivers them on
 * its own origin, so the browser API, the session cookie and the pages never involve a second site.
 * A closed list, instead of "every file in a directory", keeps the public surface of the
 * application explicit: a file that ends up in the build by mistake is not reachable, and adding a
 * screen is a reviewed change here, in the security chain that reads this catalog and in the
 * frontend build ({@code frontend/vite.config.js} lists the same documents).
 *
 * <p>The documents are the same for every visitor and carry no data: what a signed-in person sees
 * is fetched by the page from the browser API, which requires the session. That is why the pages
 * themselves need no authentication.
 */
public enum StaticPage {

  /** Public entry of the product: what it is and the way in. */
  ENTRY("/", "index.html"),

  /** Start page of a signed-in person, and where a successful sign-in lands. */
  HOME("/home", "home.html");

  /**
   * Scripts, style sheets, fonts and images the pages load. The build names each file after a hash
   * of its content, so a file never changes under the same name.
   */
  public static final String ASSETS_PATH_PATTERN = "/assets/**";

  /** Directory of those files inside the built interface. */
  static final String ASSETS_DIRECTORY = "assets/";

  private final String path;
  private final String file;

  StaticPage(String path, String file) {
    this.path = path;
    this.file = file;
  }

  /**
   * Address of the page, matched exactly: no trailing slash, no file extension.
   *
   * @return the request path
   */
  public String path() {
    return path;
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
