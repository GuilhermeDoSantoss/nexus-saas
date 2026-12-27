/**
 * Start of a signed-in person (`/home`): the page a sign-in lands on, and where the brand link of
 * every internal page leads.
 *
 * The backend always sends a successful sign-in to this one fixed address: it follows no
 * destination a request could supply, so a sign-in can never be turned into a redirect to
 * somewhere else. This page then puts the person where their work is (start-destination.js): the
 * creation form for somebody with no organization, the organization of somebody with exactly one,
 * the list otherwise.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations`, through the shared
 * start of the internal pages (app-page.js). States:
 *
 *   loading     the skeleton already in the document, until both answers arrive;
 *   signed out  the browser goes to the entry page, which says so when the session expired;
 *   signed in   the browser goes on to the first page, replacing this one in the history so the
 *               back button does not land on a page that immediately leaves again;
 *   error       the shared error state, with the account menu still available.
 *
 * It shows no data of its own and decides nothing about access.
 */
import { openAppPage } from '../../shared/components/app-page.js';
import { startDestination } from './start-destination.js';

const content = /** @type {HTMLElement} */ (document.getElementById('home-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const page = await openAppPage({ header, content });
if (page) {
  window.location.replace(startDestination(page.organizations));
}
