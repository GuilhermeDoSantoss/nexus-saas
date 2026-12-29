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

  /**
   * Start of a signed-in person, and where a successful sign-in lands. The page reads what the
   * person belongs to and sends the browser to the screen that fits: the creation form for someone
   * with no organization, the organization of someone with exactly one, the list otherwise.
   */
  HOME("/home", "home.html"),

  /** The organizations of the signed-in person: where one is chosen and another can be created. */
  ORGANIZATIONS("/organizations", "organizations.html"),

  /** Form that creates an organization; the first screen of a person who belongs to none. */
  NEW_ORGANIZATION("/new-organization", "new-organization.html"),

  /**
   * One organization. Which one is named in the query string ({@code ?organization=<id>}), which
   * this application ignores when serving the document: the page reads it and asks the browser API,
   * and the API resolves it against the person's active membership on every request. An identifier
   * typed by hand therefore reveals nothing; it only changes which request is refused.
   */
  ORGANIZATION_OVERVIEW("/overview", "overview.html"),

  /**
   * The projects of one organization, named in the query string like the overview. The document is
   * public and empty: which projects a person is answered (every project for an owner or an
   * administrator, the ones they participate in for the other roles) and who may create one are
   * decided by the browser API on every request, as is the plan limit a creation is checked
   * against.
   */
  ORGANIZATION_PROJECTS("/projects", "projects.html"),

  /**
   * One project. The organization and the project are named in the query string ({@code
   * ?organization=<id>&project=<id>}), ignored when the document is served. The browser API answers
   * a project that does not exist, one of another organization and one the person does not
   * participate in with the same refusal, so an identifier typed by hand does not even reveal
   * whether a project exists.
   */
  PROJECT("/project", "project.html"),

  /**
   * The members and the invitations of one organization, named in the query string like the
   * overview. The document is public and empty for the same reason: who may read the list, change a
   * role, remove someone or invite is decided by the browser API on every request, against the
   * active membership and the permission matrix. Serving the page to someone whose role may not
   * read members discloses nothing; the page only shows the refusal.
   */
  ORGANIZATION_MEMBERS("/members", "members.html"),

  /**
   * The plan in force and its usage in one organization, named in the query string like the
   * overview, next to what each plan offers. The document is public and says nothing about an
   * organization: what its script writes without asking the application is the offer of each plan,
   * which is public too. The plan, its period and the usage are answered by the browser API to the
   * active members, and nothing here contracts a plan: a paid period starts only from a confirmed
   * payment, decided by the application.
   */
  ORGANIZATION_PLAN("/plan", "plan.html"),

  /**
   * The audit trail of one organization, named in the query string like the overview, together with
   * the filters in use. The document is public and empty: the browser API answers the trail to an
   * owner or an administrator only, judged by the membership active at each request, and validates
   * every filter again. Nothing the query string holds is read here, so it can neither select nor
   * reveal an event.
   */
  ORGANIZATION_AUDIT("/audit", "audit.html"),

  /**
   * The settings of one organization, named in the query string like the overview: its data and the
   * change of its name. The document is public and empty; the browser API accepts the change only
   * from an owner, on the version of the organization that person saw.
   */
  ORGANIZATION_SETTINGS("/settings", "settings.html"),

  /**
   * Acceptance of an invitation. The token of the invitation travels in the fragment of the address
   * ({@code #token=...}), which a browser never sends to a server: it reaches no access log, no
   * trace and no {@code Referer}, and arrives only in the body of the request that accepts it.
   */
  INVITATION("/invitation", "invitation.html");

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
