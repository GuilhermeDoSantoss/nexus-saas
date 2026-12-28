/**
 * How every internal page starts: who is signed in, which organizations they have, the header,
 * and what happens when there is no session.
 *
 * An internal page is a public, empty document (the backend serves it to anyone); what it shows
 * comes from the browser API, which requires the session cookie. The order below is the same on
 * every page, and it is here so that no page can forget a step:
 *
 *   1. read the session. No session: leave for the entry page, which says why when the session
 *      ended by its time limits. Nothing else is requested for a visitor;
 *   2. start watching the session (session-recovery.js), so a `401` later on becomes one notice
 *      that keeps what the person typed, and a page left open is not reused by whoever signs in
 *      next on the same browser;
 *   3. read the person's organizations, which the header needs on every page: the organization on
 *      screen must be named, and the others must be one step away;
 *   4. draw the header and, on a page of an organization, the navigation between its pages
 *      (organization-nav.js), and hand the page what was read.
 *
 * A failure at any step is shown with the shared error state and a way to try again. When the
 * organizations cannot be read the header is still drawn, with the account menu, so the person can
 * at least sign out.
 *
 * Depends on `GET /app/api/v1/session`, `GET /app/api/v1/organizations` and `POST /app/logout`.
 * Decides nothing about access: every list and every identifier comes from the backend, and the
 * backend judges each request again.
 */
import { listMyOrganizations } from '../api/organizations-api.js';
import { ENTRY_PATH, providerSignOutTarget, readSession, signOut } from '../api/session-api.js';
import { ORGANIZATIONS_PATH } from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { reloadWhenRestoredFromHistory } from '../utils/page-restore.js';
import { renderAppHeader } from './app-header.js';
import { setButtonBusy } from './busy-button.js';
import { errorState } from './error-state.js';
import { renderOrganizationNav } from './organization-nav.js';
import { watchSession } from './session-recovery.js';
import { showToast } from './toast.js';

/**
 * What a page receives once it may draw.
 *
 * @typedef {object} AppPage
 * @property {import('../api/session-api.js').Session} session the signed-in session
 * @property {Array<import('../api/organizations-api.js').MyOrganization>} organizations the
 *   organizations of the signed-in person, as the backend listed them
 */

/**
 * True from the activation of "Sair" until the sign-out fails. The button's own busy state would
 * be enough for one control; the flag keeps the rule true if a page offers a second way out.
 */
let signingOut = false;

/**
 * Ends the session: the local one through the API, then the identity provider's by navigation.
 *
 * The request is sent once: a second activation is ignored while the first is in flight, and the
 * button stays busy until the browser leaves the page. If the local sign-out fails the person is
 * still signed in, is told so, and may try again.
 *
 * @param {import('../api/session-api.js').Session} session the session being ended
 * @param {HTMLButtonElement} button the control that was activated
 * @returns {Promise<void>}
 */
async function endSession(session, button) {
  if (signingOut) {
    return;
  }
  signingOut = true;
  setButtonBusy(button, true);
  try {
    await signOut();
  } catch {
    signingOut = false;
    setButtonBusy(button, false);
    // "Sair" is an item of the account menu, and the menu closed when it was activated: the
    // button cannot take the focus back while hidden. The control that opens the menu takes it,
    // so somebody using the keyboard is one key away from trying again.
    const held = document.activeElement;
    if (held === null || held === document.body) {
      /** @type {HTMLElement | null | undefined} */ (
        button.closest('.dropdown')?.querySelector('[data-bs-toggle="dropdown"]')
      )?.focus();
    }
    showToast({
      variant: 'danger',
      title: 'Não foi possível sair',
      message: 'Sua sessão continua ativa. Verifique a conexão e tente novamente.',
    });
    return;
  }
  window.location.assign(providerSignOutTarget(session));
}

/**
 * Sends a visitor without a session to the entry page.
 *
 * `replace`: the back button must not return to a page that immediately leaves again. Only a
 * session that ended is announced there; a visitor who never signed in is not told that a session
 * expired.
 *
 * @param {boolean} expired whether a session existed and reached its time limits
 * @returns {void}
 */
export function leaveForEntryPage(expired) {
  window.location.replace(expired ? `${ENTRY_PATH}?session=expired` : ENTRY_PATH);
}

/**
 * Draws the header of a signed-in page, with the sign-out wired.
 *
 * @param {HTMLElement} header the `<header>` element of the page
 * @param {object} options
 * @param {import('../api/session-api.js').Session} options.session the signed-in session
 * @param {Array<import('../api/organizations-api.js').MyOrganization> | null} options.organizations
 *   the person's organizations, or null when the list is not available
 * @param {string | null} [options.organizationId] the organization the page shows, if any
 * @returns {void}
 */
export function showAppHeader(header, { session, organizations, organizationId = null }) {
  renderAppHeader(header, {
    session,
    organizations,
    currentOrganizationId: organizationId,
    onSignOut: (button) => endSession(session, button),
  });
}

/**
 * The link to the person's organizations: the way out every state that is not the content of a
 * page offers (an organization that was not found or is suspended, an invitation that was
 * refused). One definition, so the destination and the wording cannot drift between pages.
 *
 * @returns {HTMLAnchorElement}
 */
export function organizationsLink() {
  return /** @type {HTMLAnchorElement} */ (
    el('a', {
      className: 'btn btn-secondary',
      text: 'Ver suas organizações',
      attrs: { href: ORGANIZATIONS_PATH },
    })
  );
}

/**
 * Replaces the loading skeleton of a page with its content.
 *
 * @param {HTMLElement} content the region the page draws in (`aria-busy` while loading)
 * @param {...(Node | string)} nodes what the page shows
 * @returns {void}
 */
export function showContent(content, ...nodes) {
  render(content, ...nodes);
  content.removeAttribute('aria-busy');
}

/**
 * Shows a failure to load the page.
 *
 * The error is all the page shows in this state, so its title is the page's main heading. Trying
 * again reloads the document: the page starts over from the session.
 *
 * @param {HTMLElement} content the region the page draws in
 * @param {unknown} error what the request threw
 * @returns {void}
 */
export function showPageError(content, error) {
  showContent(
    content,
    errorState(error, { headingLevel: 1, onRetry: () => window.location.reload() }),
  );
}

/**
 * Starts an internal page.
 *
 * @param {object} options
 * @param {HTMLElement} options.header the `<header>` element of the page
 * @param {HTMLElement} options.content the region the page draws in
 * @param {string | null} [options.organizationId] the organization the address names, for the
 *   pages that show one
 * @param {HTMLElement | null} [options.navigation] the `<nav>` element of a page of an
 *   organization, where the navigation between its pages is drawn
 * @param {import('./organization-nav.js').OrganizationSection} [options.section] which of those
 *   pages this one is; required with `navigation`
 * @returns {Promise<AppPage | null>} what the page needs to draw, or null when there is nothing
 *   left for it to do: the browser is leaving for the entry page, or the failure is on screen
 */
export async function openAppPage({
  header,
  content,
  organizationId = null,
  navigation = null,
  section,
}) {
  // A page restored from the browser's history loads again instead of showing what it showed.
  reloadWhenRestoredFromHistory();

  let state;
  try {
    state = await readSession();
  } catch (error) {
    showPageError(content, error);
    return null;
  }
  if (!state.signedIn) {
    leaveForEntryPage(state.expired);
    return null;
  }
  const { session } = state;
  watchSession({ identityId: session.identityId });

  let organizations;
  try {
    organizations = await listMyOrganizations();
  } catch (error) {
    showAppHeader(header, { session, organizations: null });
    showPageError(content, error);
    return null;
  }
  showAppHeader(header, { session, organizations, organizationId });
  if (navigation && section) {
    renderOrganizationNav(navigation, {
      organization: organizations.find((listed) => listed.id === organizationId),
      current: section,
    });
  }
  return { session, organizations };
}
