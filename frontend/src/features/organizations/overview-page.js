/**
 * The page of one organization (`/overview?organization=<id>`).
 *
 * Today it confirms where the person is and what they may do there: the organization, its short
 * name and status, and the person's role with what that role allows. The indicators of the
 * organization (projects, tasks, usage of the plan) are a later delivery and will be drawn at this
 * same address; nothing here imitates them.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * `GET /app/api/v1/organizations/{tenantId}`. States:
 *
 *   loading    the skeleton already in the document;
 *   content    the organization, as the backend answered it for this person;
 *   suspended  `403 tenant.suspended`: the organization is named (it is in the person's list),
 *              the suspension is explained, and nothing else is shown;
 *   not found  the address names no organization, or one the backend does not show to this
 *              person (`404 tenant.not_found`). The two are told apart nowhere: an identifier
 *              typed by hand learns nothing, not even whether the organization exists;
 *   error      the shared error state, with a retry.
 *
 * The organization comes from the address and from nowhere else (app-routes.js). It is checked
 * for form, bound to an organization scope, and every request of this page goes through that
 * scope: a page opened on one organization cannot ask for another, whatever happens in another
 * tab. Whether the person may see it is the backend's decision, made again on every request.
 */
import { readOrganization } from '../../shared/api/organizations-api.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { ApiError } from '../../shared/api/problem.js';
import { openAppPage, organizationsLink, showContent } from '../../shared/components/app-page.js';
import { errorState } from '../../shared/components/error-state.js';
import {
  SUSPENDED_CODE,
  isOrganizationNotFound,
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { showToast } from '../../shared/components/toast.js';
import { organizationInAddress, overviewAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

const content = /** @type {HTMLElement} */ (document.getElementById('overview-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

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
 *   holds: (organization: import('../../shared/api/organizations-api.js').MyOrganization) => boolean,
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
 * Only an active organization reaches the content of this page today (a suspended one is refused
 * and has its own state), but the label is read from the answer and not assumed: a status this
 * page does not know is shown as unknown, never as active.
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
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization the
 *   organization on screen, as the backend answered it
 * @param {string} organizationId the identifier the address names, already checked for form; the
 *   address is rewritten from it and not from a value of the response
 * @returns {void}
 */
function confirmArrival(organization, organizationId) {
  const parameters = new URLSearchParams(window.location.search);
  const arrival = Object.keys(ARRIVALS).find((mark) => parameters.get(mark) === '1');
  if (!arrival) {
    return;
  }
  if (ARRIVALS[arrival].holds(organization)) {
    // The name is data; the toast writes its texts as text.
    showToast({
      variant: 'success',
      ...ARRIVALS[arrival].notice(organization.name, describeRole(organization.role).label),
    });
  }
  // The address keeps only the organization: a reload or a shared link confirms nothing again.
  window.history.replaceState(null, '', overviewAddress(organizationId));
}

/** One label and value pair of a detail list. */
function detail(term, value) {
  return el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el('dd', { className: 'nx-detail-list__value' }, [value]),
  ]);
}

/**
 * Renders the organization.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization the answer
 *   of the backend for this person
 * @param {string} organizationId the identifier the address names, already checked for form
 * @returns {void}
 */
function showOrganization(organization, organizationId) {
  const role = describeRole(organization.role);
  const status = Object.hasOwn(STATUSES, organization.status)
    ? STATUSES[/** @type {keyof typeof STATUSES} */ (organization.status)]
    : UNKNOWN_STATUS;
  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: 'Organização' }),
        el('h1', { className: 'nx-page-header__title', text: organization.name }),
      ]),
    ]),
    el('div', { className: 'nx-card-grid' }, [
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'role-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Seu papel',
            attrs: { id: 'role-title' },
          }),
          el('p', { className: 'mb-0' }, [
            el('span', { className: 'badge nx-badge nx-badge--primary', text: role.label }),
          ]),
          role.description && el('p', { className: 'text-secondary mb-0', text: role.description }),
        ]),
      ]),
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'organization-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Dados da organização',
            attrs: { id: 'organization-title' },
          }),
          el('dl', { className: 'nx-detail-list' }, [
            detail('Nome', el('span', { text: organization.name })),
            detail('Identificador', el('span', { className: 'nx-code', text: organization.slug })),
            detail(
              'Situação',
              el('span', { className: `badge nx-badge ${status.className}`.trim() }, [
                el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
                status.label,
              ]),
            ),
          ]),
        ]),
      ]),
    ]),
    el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'next-title' } }, [
      el('h2', { className: 'nx-note__title', text: 'Em construção', attrs: { id: 'next-title' } }),
      el('p', {
        className: 'nx-note__text',
        text: 'As telas de projetos, tarefas, planos e auditoria desta organização ainda estão sendo construídas. As regras de cada papel já são aplicadas pelo servidor.',
      }),
    ]),
  );
  confirmArrival(organization, organizationId);
}

/**
 * Loads the organization the address names and renders the state the answer leads to.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page the session and the person's
 *   organizations
 * @param {string | null} organizationId the identifier in the address, already checked for form
 * @returns {Promise<void>}
 */
async function load(page, organizationId) {
  if (organizationId === null) {
    showContent(content, ...organizationNotFound());
    return;
  }
  const scope = createOrganizationScope(organizationId);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  try {
    showOrganization(await readOrganization(scope), organizationId);
  } catch (error) {
    if (isCancellation(error)) {
      return;
    }
    if (error instanceof ApiError && error.code === SUSPENDED_CODE) {
      showContent(
        content,
        ...organizationSuspended(page.organizations.find((listed) => listed.id === organizationId)),
      );
      return;
    }
    // What was asked for here is the organization itself, so any `404` is about it, with or
    // without the code a page of members or projects needs to tell it from a missing entry.
    if (error instanceof ApiError && (error.status === 404 || isOrganizationNotFound(error))) {
      showContent(content, ...organizationNotFound());
      return;
    }
    showContent(
      content,
      errorState(error, {
        headingLevel: 1,
        onRetry: () => window.location.reload(),
        actions: [organizationsLink()],
      }),
    );
  }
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
  await load(page, organizationId);
}
