/**
 * The organizations of the signed-in person (`/organizations`): where one is chosen.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations`, through the shared
 * start of the internal pages (app-page.js). States:
 *
 *   loading  the skeleton already in the document;
 *   empty    the person belongs to no organization yet: why, and the two ways in (create one, or
 *            open the invitation link they received);
 *   content  one entry per organization, with the person's role and, for a suspended one, what
 *            the suspension means;
 *   error    the shared error state.
 *
 * Every entry is a link to the page of that organization. Choosing one writes nothing anywhere:
 * the organization travels in the address (app-routes.js), so two tabs can stay on two
 * organizations. A suspended organization is listed and can be opened; its page explains the
 * suspension, and the backend refuses every operation on it. A membership that was revoked simply
 * is not in the list the backend returns.
 */
import { Building2, ChevronRight, Plus } from 'lucide';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { NEW_ORGANIZATION_PATH, overviewAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

const content = /** @type {HTMLElement} */ (document.getElementById('organizations-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

/**
 * The link that leads to the creation form.
 *
 * @param {string} label text of the link
 * @returns {HTMLElement} an anchor styled as the primary action
 */
function createLink(label) {
  return el('a', { className: 'btn btn-primary', attrs: { href: NEW_ORGANIZATION_PATH } }, [
    icon(Plus),
    el('span', { text: label }),
  ]);
}

/**
 * One organization of the list.
 *
 * The whole entry is one link (`stretched-link` on the name), so the target is large and the
 * accessible name is the name of the organization; role and status are read after it as text.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization an entry
 *   of the backend's list
 * @returns {HTMLElement} the list item
 */
function organizationEntry(organization) {
  const suspended = organization.status === 'SUSPENDED';
  return el('li', { className: 'nx-org-list__item' }, [
    el('div', { className: 'nx-org-list__body' }, [
      el('h2', { className: 'nx-org-list__name' }, [
        // The name was typed by whoever created the organization: written as text.
        el('a', {
          className: 'stretched-link nx-org-list__link',
          text: organization.name,
          attrs: { href: overviewAddress(organization.id) },
        }),
      ]),
      el('p', { className: 'nx-org-list__meta' }, [
        el('span', { className: 'badge nx-badge', text: describeRole(organization.role).label }),
        suspended &&
          el('span', { className: 'badge nx-badge nx-badge--warning', text: 'Suspensa' }),
        el('span', { className: 'nx-code nx-org-list__slug', text: organization.slug }),
      ]),
      suspended &&
        el('p', {
          className: 'nx-org-list__note',
          text: 'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão.',
        }),
    ]),
    icon(ChevronRight, { className: 'nx-org-list__chevron' }),
  ]);
}

/**
 * Renders the page for the organizations the backend listed.
 *
 * @param {Array<import('../../shared/api/organizations-api.js').MyOrganization>} organizations the
 *   person's organizations
 * @returns {void}
 */
function showOrganizations(organizations) {
  const heading = el('div', { className: 'nx-page-header' }, [
    el('div', {}, [
      el('h1', { className: 'nx-page-header__title', text: 'Suas organizações' }),
      el('p', {
        className: 'nx-page-header__subtitle',
        text: 'Escolha onde trabalhar. Os dados de cada organização ficam separados.',
      }),
    ]),
    organizations.length > 0 && createLink('Nova organização'),
  ]);

  if (organizations.length === 0) {
    showContent(
      content,
      heading,
      el('div', { className: 'card' }, [
        el('div', { className: 'card-body' }, [
          emptyState({
            iconNode: Building2,
            title: 'Você ainda não participa de nenhuma organização',
            description:
              'Crie a sua para começar. Se você recebeu um convite, abra o link do convite para entrar na organização que convidou você.',
            actions: [createLink('Criar organização')],
            headingLevel: 2,
          }),
        ]),
      ]),
    );
    return;
  }

  showContent(
    content,
    heading,
    el(
      'ul',
      { className: 'nx-org-list', attrs: { 'aria-label': 'Suas organizações' } },
      organizations.map(organizationEntry),
    ),
  );
}

const page = await openAppPage({ header, content });
if (page) {
  showOrganizations(page.organizations);
}
