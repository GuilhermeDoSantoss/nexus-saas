/**
 * The overview of one organization (`/overview?organization=<id>`): where a person lands, and what
 * they need to decide what to do next.
 *
 *   the numbers        projects, tasks and people, and how far the work has gone, or the first
 *                      steps of an organization that has no work yet (work-summary.js);
 *   recent activity    the latest events, for a proprietário or an administrador
 *                      (recent-activity.js);
 *   usage of the plan  the card shared with the projects page (plan-usage.js);
 *   the person         their role, with what it allows, and the data of the organization;
 *   shortcuts          the way to the main actions of their role.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and,
 * through the parts, on `GET /summary`, `/audit` and `/usage` of the organization. States:
 *
 *   loading    the skeleton already in the document;
 *   content    the page at once, from the list of organizations, and each part as it arrives. A
 *              part that fails says so in its place and is tried again alone;
 *   suspended  the organization is named (it is in the person's list), the suspension is
 *              explained, and nothing else is shown;
 *   not found  the address names no organization, or one that is not of this person. The two are
 *              told apart nowhere: an identifier typed by hand learns nothing, not even whether
 *              the organization exists.
 *
 * Rules that matter when changing this:
 *
 * - Nothing on this page is made up: every number comes from an answer of the backend, and what
 *   the person's role may not read is not asked for.
 * - The organization comes from the address and from nowhere else (app-routes.js), is bound to an
 *   organization scope, and every request goes through that scope: a page opened on one
 *   organization cannot ask for another, whatever happens in another tab.
 * - The page only reads. A shortcut leads to the page that owns the action, which decides again
 *   what the role may do; none of them is disabled from a number on this screen.
 */
import { FolderPlus, UserPlus } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { icon } from '../../shared/components/icon.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { createPlanUsage } from '../../shared/components/plan-usage.js';
import { showToast } from '../../shared/components/toast.js';
import {
  NEW_MARK,
  membersAddress,
  organizationInAddress,
  projectsAddress,
  takeAddressMark,
} from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import {
  canCreateProject,
  canManageInvitations,
  canReadAudit,
  readsAllProjects,
} from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import { createRecentActivity } from './recent-activity.js';
import { createWorkSummary } from './work-summary.js';

/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */

const content = /** @type {HTMLElement} */ (document.getElementById('overview-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as overview.html declares it. */
const PAGE_TITLE = document.title;

/**
 * Marks left in the address by the page the person came from, and what to say about each. Read
 * once and removed from the address, so a reload does not repeat a confirmation.
 *
 * A mark is a hint typed into an address, and anybody can type one. What the confirmation states
 * is therefore taken from the answer of the backend, and a mark the answer contradicts confirms
 * nothing: whoever creates an organization is its owner, so `created` on the page of somebody who
 * is not the owner was not left by a creation.
 *
 * @type {Record<string, {
 *   holds: (organization: MyOrganization) => boolean,
 *   notice: (name: string, role: string) => { title: string, message: string },
 * }>}
 */
const ARRIVALS = {
  created: {
    holds: (organization) => organization.role === 'OWNER',
    notice: (name) => ({
      title: 'Organização criada',
      message: `Você é a pessoa proprietária de ${name}.`,
    }),
  },
  joined: {
    // What this notice states about the person is the participation and the role, and both are
    // read from the answer: whoever is shown this page participates with the role it names.
    holds: () => true,
    notice: (name, role) => ({
      title: 'Convite aceito',
      message: `Você agora participa de ${name} como ${role}.`,
    }),
  },
};

/**
 * How the status of an organization is shown. A status is never a color alone: the word says it.
 *
 * A suspended organization has its own state and never reaches the content of this page, but the
 * label is read from the answer and not assumed: a status this page does not know is shown as
 * unknown, never as active.
 */
const STATUSES = {
  ACTIVE: { label: 'Ativa', className: 'nx-badge--success' },
  SUSPENDED: { label: 'Suspensa', className: 'nx-badge--warning' },
};
// The badge without a variant is the neutral one.
const UNKNOWN_STATUS = { label: 'Não informada', className: '' };

/**
 * Confirms what the person just did, when the address says they arrived from doing it.
 *
 * @param {MyOrganization} organization the organization on screen, as the backend listed it
 * @returns {void}
 */
function confirmArrival(organization) {
  for (const [mark, arrival] of Object.entries(ARRIVALS)) {
    // Taken out of the address even when it is not confirmed: a mark is read once.
    if (takeAddressMark(mark) && arrival.holds(organization)) {
      // The name is data; the toast writes its texts as text.
      showToast({
        variant: 'success',
        ...arrival.notice(organization.name, describeRole(organization.role).label),
      });
    }
  }
}

/**
 * The way to the main actions of the person's role.
 *
 * Links, because each action lives in another page: that page opens its form (`NEW_MARK`). They
 * are the same whatever the usage of the plan says: only the backend knows whether there is a
 * slot at the moment of the creation, and its refusal explains what frees one.
 *
 * @param {MyOrganization} organization
 * @returns {HTMLElement}
 */
function shortcuts({ id, role }) {
  const toCreate = { [NEW_MARK]: '1' };
  return el('div', { className: 'nx-page-header__actions' }, [
    canManageInvitations(role) &&
      el('a', { className: 'btn btn-secondary', attrs: { href: membersAddress(id, toCreate) } }, [
        icon(UserPlus),
        el('span', { text: 'Convidar pessoa' }),
      ]),
    canCreateProject(role)
      ? el('a', { className: 'btn btn-primary', attrs: { href: projectsAddress(id, toCreate) } }, [
          icon(FolderPlus),
          el('span', { text: 'Novo projeto' }),
        ])
      : el('a', {
          className: 'btn btn-primary',
          text: 'Ver seus projetos',
          attrs: { href: projectsAddress(id) },
        }),
  ]);
}

/** One label and value pair of a detail list. */
function detail(term, value) {
  return el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el('dd', { className: 'nx-detail-list__value' }, [value]),
  ]);
}

/** The person's role in the organization and what it allows. */
function roleCard(role) {
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'role-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('h2', { className: 'card-title mb-0', text: 'Seu papel', attrs: { id: 'role-title' } }),
      el('p', { className: 'mb-0' }, [
        el('span', { className: 'badge nx-badge nx-badge--primary', text: role.label }),
      ]),
      role.description && el('p', { className: 'text-secondary mb-0', text: role.description }),
    ]),
  ]);
}

/** The data that identify the organization. */
function organizationCard({ name, slug, status: code }) {
  const status = Object.hasOwn(STATUSES, code)
    ? STATUSES[/** @type {keyof typeof STATUSES} */ (code)]
    : UNKNOWN_STATUS;
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'organization-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('h2', {
        className: 'card-title mb-0',
        text: 'Dados da organização',
        attrs: { id: 'organization-title' },
      }),
      el('dl', { className: 'nx-detail-list' }, [
        detail('Nome', el('span', { text: name })),
        detail('Identificador', el('span', { className: 'nx-code', text: slug })),
        detail(
          'Situação',
          el('span', { className: `badge nx-badge ${status.className}`.trim() }, [
            el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
            status.label,
          ]),
        ),
      ]),
    ]),
  ]);
}

/**
 * Draws the page for an organization that can be shown.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {MyOrganization} context.organization the organization on screen, as the backend listed
 *   it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showOverview({ session, organization, scope }) {
  // What the parts ask of the page. Declared before them and using them: the functions only run
  // after they exist.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'overview',
    organization,
    pageTitle: PAGE_TITLE,
    // Nothing on this page changes data, so nothing asks for this yet: it is what a change made
    // here will need, and the page host does not exist without it.
    refresh: () => parts.forEach((part) => part.refresh()),
    cancel: () => parts.forEach((part) => part.cancel()),
  });
  const context = { session, organization, scope, page };
  const summary = createWorkSummary(context);
  const usage = createPlanUsage(context);
  // A role that is not answered the trail does not ask for it: the card is not even created.
  const activity = canReadAudit(organization.role) ? createRecentActivity(context) : null;
  const parts = [summary, usage, activity].filter((part) => part !== null);

  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: 'Organização' }),
        el('h1', { className: 'nx-page-header__title', text: organization.name }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: readsAllProjects(organization.role)
            ? 'O andamento dos projetos e das tarefas desta organização.'
            : 'O andamento dos projetos de que você participa nesta organização.',
        }),
      ]),
      shortcuts(organization),
    ]),
    // The numbers come first in the document too, unlike the split of a list: on a narrow screen
    // they are what the person came for.
    el('div', { className: 'nx-split' }, [
      el('div', { className: 'nx-stack' }, [summary.element, activity?.element]),
      el('div', { className: 'nx-stack' }, [
        usage.element,
        roleCard(describeRole(organization.role)),
        organizationCard(organization),
      ]),
    ]),
  );
  parts.forEach((part) => part.open());
  confirmArrival(organization);
}

/**
 * Decides which state the page starts in and draws it.
 *
 * The organization and the person's role in it come from the list read when the page opened, so
 * nothing is requested for an address that names no organization of this person or for a
 * suspended one.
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
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showOverview({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'overview',
});
if (page) {
  start(page, organizationId);
}
