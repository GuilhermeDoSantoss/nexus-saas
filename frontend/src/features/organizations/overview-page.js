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
import { SearchX, TriangleAlert } from 'lucide';
import { readOrganization } from '../../shared/api/organizations-api.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { ApiError } from '../../shared/api/problem.js';
import { openAppPage, organizationsLink, showContent } from '../../shared/components/app-page.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { errorState } from '../../shared/components/error-state.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import { organizationInAddress, overviewAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

const content = /** @type {HTMLElement} */ (document.getElementById('overview-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));

const SUSPENDED_CODE = 'tenant.suspended';

/** Refusal of an identifier the backend does not take as one; shown exactly like "not found". */
const INVALID_IDENTIFIER_CODE = 'tenant.invalid_identifier';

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
        text: 'As telas de membros e convites, projetos, tarefas, planos e auditoria desta organização ainda estão sendo construídas. As regras de cada papel já são aplicadas pelo servidor.',
      }),
    ]),
  );
  confirmArrival(organization, organizationId);
}

/**
 * Renders the suspended state.
 *
 * The name comes from the person's own list, where a suspended organization still appears; the
 * refusal itself carries nothing about the organization.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization | undefined} listed the
 *   entry of the person's list for this organization, when there is one
 * @returns {void}
 */
function showSuspended(listed) {
  const title = listed ? `${listed.name} está suspensa` : 'Esta organização está suspensa';
  showContent(
    content,
    el('div', { className: 'alert alert-warning nx-alert', attrs: { role: 'alert' } }, [
      icon(TriangleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('h1', { className: 'alert-heading', text: title }),
        el('p', {
          text: 'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão. Nada pode ser consultado ou alterado até a reativação.',
        }),
        // Said so that it is true for every role: the owner reading this is "who administers" it,
        // and the one who can lift the suspension is the platform operator, not somebody in the
        // organization (docs/operations/runbooks/organization-suspension.md).
        el('p', {
          text: 'Só a equipe que opera o Nexus suspende e reativa uma organização: quem administra esta pode pedir a ela o motivo e a reativação.',
        }),
      ]),
    ]),
    el('div', { className: 'nx-error-state__actions' }, [organizationsLink()]),
  );
}

/** Renders the state for an address that names no organization this person can see. */
function showNotFound() {
  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: SearchX,
          title: 'Não encontramos esta organização',
          description:
            'O endereço pode estar incompleto, ou você não participa dela. Se alguém convidou você, abra o link do convite.',
          actions: [organizationsLink()],
          headingLevel: 1,
        }),
      ]),
    ]),
  );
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
    showNotFound();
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
      showSuspended(page.organizations.find((listed) => listed.id === organizationId));
      return;
    }
    if (
      error instanceof ApiError &&
      (error.status === 404 || error.code === INVALID_IDENTIFIER_CODE)
    ) {
      showNotFound();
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
const page = await openAppPage({ header, content, organizationId });
if (page) {
  await load(page, organizationId);
}
