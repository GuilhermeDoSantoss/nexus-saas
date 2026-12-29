/**
 * The navigation between the pages of one organization.
 *
 * It sits right under the header of every page that shows an organization and answers "what else
 * is there in this organization, and where am I". Each entry is a real link to another page (the
 * interface is one document per screen), and the page on screen is marked with
 * `aria-current="page"`, which is what a screen reader announces and what the style draws.
 *
 * Which entries a person sees follows their role (permissions.js), so nobody is offered a page
 * that can only refuse them. That is a courtesy: the role comes from the list of organizations
 * read when the page opened, the backend judges every request again, and a page reached by typing
 * its address shows the refusal like any other.
 *
 * An organization that is not active has no navigation: none of its pages would show anything.
 */
import {
  auditAddress,
  membersAddress,
  overviewAddress,
  planAddress,
  projectsAddress,
  settingsAddress,
} from '../utils/app-routes.js';
import { el, render } from '../utils/dom.js';
import { canListMembers, canOpenSettings, canReadAudit } from '../utils/permissions.js';

/**
 * The pages of an organization, in the order shown.
 *
 * @type {Array<{
 *   key: string,
 *   label: string,
 *   address: (tenantId: string) => string,
 *   offered: (role: unknown) => boolean,
 * }>}
 */
const SECTIONS = [
  { key: 'overview', label: 'Visão geral', address: overviewAddress, offered: () => true },
  // Every role reads projects; which ones a role is answered is the backend's decision.
  { key: 'projects', label: 'Projetos', address: projectsAddress, offered: () => true },
  { key: 'members', label: 'Membros', address: membersAddress, offered: canListMembers },
  // Every role reads the plan and its usage (`PLAN_READ_USAGE`); contracting is what is restricted.
  { key: 'plan', label: 'Plano', address: planAddress, offered: () => true },
  { key: 'audit', label: 'Auditoria', address: auditAddress, offered: canReadAudit },
  { key: 'settings', label: 'Configurações', address: settingsAddress, offered: canOpenSettings },
];

/** @typedef {'overview' | 'projects' | 'members' | 'plan' | 'audit' | 'settings'} OrganizationSection */

/**
 * Draws the navigation of an organization into its container, or hides the container when there
 * is nothing to navigate to.
 *
 * @param {HTMLElement} container the `<nav>` element of the page, hidden in the document
 * @param {object} options
 * @param {import('../api/organizations-api.js').MyOrganization | null | undefined} options.organization
 *   the organization on screen, as the backend listed it for this person; absent when the address
 *   names none of theirs
 * @param {OrganizationSection} options.current the page on screen
 * @returns {void}
 */
export function renderOrganizationNav(container, { organization, current }) {
  // A suspended organization accepts no operation: every one of its pages would be a refusal.
  if (!organization || organization.status !== 'ACTIVE') {
    render(container);
    container.hidden = true;
    return;
  }
  const sections = SECTIONS.filter((section) => section.offered(organization.role));
  render(
    container,
    el('div', { className: 'nx-container' }, [
      el(
        'ul',
        { className: 'nx-section-nav__list' },
        sections.map((section) =>
          el('li', {}, [
            el('a', {
              className: 'nx-section-nav__link',
              text: section.label,
              attrs: {
                href: section.address(organization.id),
                'aria-current': section.key === current ? 'page' : null,
              },
            }),
          ]),
        ),
      ),
    ]),
  );
  container.hidden = false;
  showCurrent(container);
  // Again once the typeface arrives: the row was placed with the letters of the fallback, and in
  // Inter the names have other widths, which can push the page on screen out of sight. Asked for
  // after the first placement, whose measuring is what makes the browser want the typeface. If it
  // never arrives the promise still settles, and the row is already where it should be.
  document.fonts?.ready.then(() => showCurrent(container));
}

/**
 * Brings the page on screen into the visible part of the row, which scrolls sideways where the
 * sections do not fit: on a phone the last ones start out of sight, and the row would not say
 * where the person is.
 *
 * Only the row moves. `scrollIntoView` could also move the page.
 *
 * @param {HTMLElement} container the row
 */
function showCurrent(container) {
  const current = container.querySelector('[aria-current="page"]');
  if (current) {
    const row = container.getBoundingClientRect();
    const link = current.getBoundingClientRect();
    // From the middle of the row to the middle of the link; the browser keeps it in range.
    container.scrollLeft += link.left + link.width / 2 - (row.left + row.width / 2);
  }
}
