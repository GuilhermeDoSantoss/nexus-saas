/**
 * The audit trail of one organization (`/audit?organization=<id>`).
 *
 * Who did what, to which item, and when, newest first, for whoever administers the organization.
 * This module is the page: which state it starts in and its layout. The filters and the events
 * are in event-list.js.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js), on
 * `GET …/audit` (audit-trail.js) and on `GET …/collaborators` for the names of the people an event
 * was done to (people-directory.js). States of the page:
 *
 *   loading        the skeleton already in the document;
 *   content        the filters and the list, with its own loading, empty and error states;
 *   no permission  the person's role does not read the trail: said plainly, with the way back,
 *                  and nothing is asked of the API;
 *   suspended      the organization is suspended: named, explained, nothing else shown;
 *   not found      the address names no organization of this person.
 *
 * Rules that matter when changing this:
 *
 * - The page only reads. Nothing here, nor in the API, changes or removes an event.
 * - The trail is administrative and carries no financial data. An action or a type of item this
 *   page has no words for is said to be unknown, never shown as its code: whatever the backend
 *   starts recording appears here only after somebody decided how.
 * - The organization comes from the address, is bound to an organization scope, and every request
 *   goes through that scope.
 * - The role was read when the page opened. Whoever loses it meanwhile is refused by the backend,
 *   and the list says so.
 */
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { createPeopleDirectory } from '../../shared/api/people-directory.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { canListCollaborators, canReadAudit } from '../../shared/utils/permissions.js';
import { createEventList } from './event-list.js';

const content = /** @type {HTMLElement} */ (document.getElementById('audit-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as audit.html declares it. */
const PAGE_TITLE = document.title;

/**
 * Draws the page for a person whose role reads the trail.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showTrail({ session, organization, scope }) {
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'audit',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => events.refresh(),
    cancel: () => events.cancel(),
  });
  const directory = createPeopleDirectory({
    scope,
    session,
    offered: canListCollaborators(organization.role),
    leavesPage: page.leavesPage,
  });
  const events = createEventList({ session, organization, scope, directory, page });

  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `Auditoria · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Auditoria' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'O que foi feito nesta organização, por quem e quando. A aplicação não altera nem apaga nenhum registro.',
        }),
      ]),
    ]),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'events-title' } }, [
      el('div', { className: 'card-body nx-stack' }, [
        el('div', {}, [
          el('h2', { className: 'card-title', text: 'Histórico', attrs: { id: 'events-title' } }),
          el('p', {
            className: 'text-secondary mb-0',
            text: 'Visível apenas para proprietários e administradores. Os nomes das pessoas são os atuais. Projetos, tarefas e convites aparecem pelo final do identificador, porque o histórico não guarda os nomes deles.',
          }),
        ]),
        events.element,
      ]),
    ]),
  );
  events.open();
}

/**
 * Decides which state the page starts in and draws it.
 *
 * Nothing is requested for an address that names no organization of this person, for a suspended
 * one, or for a role that could only be refused.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page the session and the person's
 *   organizations
 * @param {string | null} organizationId the identifier in the address, already checked for form
 * @returns {void}
 */
function start(page, organizationId) {
  const organization = page.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (!canReadAudit(organization.role)) {
    document.title = `Auditoria · ${organization.name} · Nexus`;
    showContent(
      content,
      roleWithoutAccess({
        organization,
        title: 'Seu papel não dá acesso à auditoria',
        whoHas: `Em ${organization.name}, o histórico do que foi feito é de quem é proprietário ou administrador.`,
      }),
    );
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showTrail({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({ header, content, organizationId, navigation, section: 'audit' });
if (page) {
  start(page, organizationId);
}
