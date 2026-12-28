/**
 * What the parts of a page of an organization ask of the page that holds them.
 *
 * A page of an organization is made of parts that change each other: removing a member revokes
 * invitations, archiving a project changes the usage of the plan. A part therefore never
 * refreshes itself alone, and never decides alone what a failure means: the refusal of one
 * request may be news about the whole page. The organization may have been suspended, or the
 * person may no longer belong to it, while the page was open. Whatever finds that out, a change
 * or a read of any part, the page has one reaction, and it is here, once for every page:
 *
 * - the content is replaced by the state that says what happened, and nothing in flight is drawn
 *   over it;
 * - no section of the organization is offered any longer, and the title of the document stops
 *   naming it;
 * - the organization is asked for nothing more: a refresh requested by a change that was still in
 *   flight does nothing;
 * - the keyboard focus, when it was inside what got replaced, goes to the main region instead of
 *   falling to the document.
 *
 * A page may also have an exit of its own, for what it shows inside the organization: the page of
 * a project whose project is gone. The organization is still there, so its navigation stays.
 */
import { describeError } from '../api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { showContent } from './app-page.js';
import { renderOrganizationNav } from './organization-nav.js';
import {
  SUSPENDED_CODE,
  isOrganizationNotFound,
  organizationNotFound,
  organizationSuspended,
} from './organization-states.js';
import { showToast } from './toast.js';

/**
 * @typedef {object} OrganizationPageHost
 * @property {() => void} refresh reads again what the page shows, after a change; does nothing
 *   once the page showed that it has nothing left to show
 * @property {(error: unknown, messages?: Record<string, { title: string, message: string }>) => void} reportFailure
 *   tells the person about a change that failed and brings the page up to date
 * @property {(error: unknown) => boolean} leavesPage whether a refusal, of a change or of a read,
 *   ended what the page can show; when it did, the page has already drawn that state
 * @property {() => boolean} hasLeft whether the page already showed that it has nothing left to
 *   show
 */

/**
 * An exit that belongs to one page: a refusal that ends what that page shows while the
 * organization itself is still there.
 *
 * @typedef {object} PageExit
 * @property {(error: ApiError) => boolean} matches whether the refusal is this exit
 * @property {() => Node[]} state what the page shows from then on, with its title as the main
 *   heading
 */

/**
 * Creates what the parts of a page ask of it.
 *
 * @param {object} options
 * @param {HTMLElement} options.content the region the page draws in
 * @param {HTMLElement} options.navigation where the sections of the organization are listed
 * @param {import('./organization-nav.js').OrganizationSection} options.section the section this
 *   page belongs to
 * @param {import('../api/organizations-api.js').MyOrganization} options.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {string} options.pageTitle the title of the document while it names no organization
 * @param {() => void} options.refresh reads again every part on screen
 * @param {() => void} options.cancel drops what every part has in flight
 * @param {PageExit} [options.exit] the exit of this page, when it has one
 * @returns {OrganizationPageHost}
 */
export function createOrganizationPageHost({
  content,
  navigation,
  section,
  organization,
  pageTitle,
  refresh,
  cancel,
  exit,
}) {
  /** True once the page showed that it has nothing left to show: its parts are gone. */
  let left = false;

  /** @type {OrganizationPageHost} */
  const host = {
    refresh() {
      // A change that was in flight when the page left may still ask for this: an organization
      // that accepts no operation, or is no longer the person's, is asked for nothing.
      if (!left) {
        refresh();
      }
    },
    reportFailure(error, messages) {
      if (isCancellation(error) || host.leavesPage(error)) {
        return;
      }
      if (isAnnouncedSessionLoss(error)) {
        // Nothing was changed and nothing can be read: the page stays as it is.
        return;
      }
      const { title, message } = describeError(error, { messages });
      showToast({ variant: 'danger', title, message });
      // Whatever was refused, what is on screen may be what made the person ask for it.
      host.refresh();
    },
    leavesPage(error) {
      if (!(error instanceof ApiError)) {
        return false;
      }
      const suspended = error.code === SUSPENDED_CODE;
      const organizationGone = suspended || isOrganizationNotFound(error);
      if (!organizationGone && !exit?.matches(error)) {
        return false;
      }
      if (left) {
        // Two reads in flight may both bring the news: the state is drawn once.
        return true;
      }
      left = true;
      // Nothing in flight may be drawn over the state that replaces the parts.
      cancel();
      // The control that asked for the change leaves with the parts. Without this, the keyboard
      // focus would fall to the document, and the person would be left nowhere in the page.
      const heldFocus = content.contains(document.activeElement);
      if (organizationGone) {
        showContent(
          content,
          ...(suspended ? organizationSuspended(organization) : organizationNotFound()),
        );
        // As on a fresh load of either state: no section of this organization is offered
        // anymore, and the title of the document no longer names it.
        renderOrganizationNav(navigation, { organization: undefined, current: section });
        document.title = pageTitle;
      } else {
        showContent(content, .../** @type {PageExit} */ (exit).state());
      }
      if (heldFocus) {
        content.closest('main')?.focus({ preventScroll: true });
      }
      return true;
    },
    hasLeft: () => left,
  };
  return host;
}
