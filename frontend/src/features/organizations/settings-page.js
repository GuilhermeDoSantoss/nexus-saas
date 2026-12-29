/**
 * The settings of one organization (`/settings?organization=<id>`).
 *
 * The data that identify the organization and the one of them that can be changed: its name. For
 * whoever administers it; a proprietário changes the name, an administrador reads.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * `GET` and `PATCH` of the organization (organization-settings-api.js). States of the page:
 *
 *   loading        the skeleton already in the document;
 *   content        the data, with their own loading and error states (loaded-region.js);
 *   no permission  the person's role does not administer: said plainly, with the way back, and
 *                  nothing is asked of the API;
 *   suspended      the organization is suspended: named, explained, nothing else shown;
 *   not found      the address names no organization of this person.
 *
 * Rules that matter when changing this:
 *
 * - What is offered follows the role in the last answer about the organization, not the one the
 *   page was opened with: the answer is newer. The backend judges the change again.
 * - The change names the version the person saw. When somebody changed the name meanwhile, nothing
 *   is overwritten and nothing is sent again by the page: the dialog shows what is current and the
 *   person decides (edit-dialog.js).
 * - A person who is no longer proprietário is refused before the version is even compared. The
 *   dialog says so and keeps what was typed; closing it reads the organization again, and the
 *   button leaves with the role that offered it.
 * - The name is on the header, on the title of the document and on the page, and the role decides
 *   the sections offered. A version that brings another name or another role updates all of them,
 *   so the screen never says two things about one organization.
 * - The organization comes from the address, is bound to an organization scope, and every request
 *   goes through that scope.
 */
import { Pencil } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showAppHeader, showContent } from '../../shared/components/app-page.js';
import { detailItem } from '../../shared/components/detail-list.js';
import { openEditDialog } from '../../shared/components/edit-dialog.js';
import { textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { renderOrganizationNav } from '../../shared/components/organization-nav.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { organizationStatusBadge } from '../../shared/components/organization-status.js';
import { roleWithoutAccess } from '../../shared/components/role-without-access.js';
import { showToast } from '../../shared/components/toast.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { normalizeName } from '../../shared/utils/names.js';
import { canOpenSettings, canRenameOrganization } from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import {
  NAME_FIELDS_BY_CODE,
  NAME_FIELD_MESSAGES,
  NAME_MAX_LENGTH,
  organizationNameProblem,
} from './organization-name.js';
import { readOrganization, renameOrganization } from './organization-settings-api.js';

/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */
/** @typedef {{ value: MyOrganization, etag: string }} OrganizationVersion */

const content = /** @type {HTMLElement} */ (document.getElementById('settings-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as settings.html declares it. */
const PAGE_TITLE = document.title;

/**
 * The refusal of a version that is no longer the current one, pointing at what the dialog shows
 * under it. It speaks of this request only: the name may have been changed by an earlier one of
 * the same person, whose answer never arrived.
 */
const RENAME_MESSAGES = {
  'organization.version_mismatch': {
    title: 'O nome mudou enquanto você editava',
    message: 'Este envio não alterou nada. Veja abaixo como está agora antes de salvar de novo.',
  },
};

/**
 * Draws the page for a person whose role administers the organization.
 *
 * @param {object} context
 * @param {import('../../shared/components/app-page.js').AppPage} context.app the session and the
 *   person's organizations
 * @param {MyOrganization} context.organization the organization on screen, as the backend listed
 *   it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showSettings({ app, organization, scope }) {
  /** What was last read about the organization; null until the first answer. */
  let version = /** @type {OrganizationVersion | null} */ (null);
  /** The organization as the header, the navigation and the title show it now. */
  let shown = organization;

  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'settings',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => details.refresh(),
    cancel: () => details.cancel(),
  });

  const eyebrow = el('p', { className: 'nx-page-header__eyebrow' });
  const rename = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button', hidden: true } }, [
      icon(Pencil),
      el('span', { text: 'Alterar nome' }),
    ])
  );
  rename.addEventListener('click', askName);

  /** Writes the name where the page has it. It was typed by a person: always as text. */
  function writeName() {
    document.title = `Configurações · ${shown.name} · Nexus`;
    eyebrow.textContent = shown.name;
  }

  /**
   * Takes a version as the current one, and brings what is outside the data up to it: the button,
   * the name above the page and on the title, and the name and the role on the header, with the
   * sections that role is offered.
   *
   * @param {OrganizationVersion} read
   */
  function adopt(read) {
    version = read;
    const { name, role } = read.value;
    rename.hidden = !canRenameOrganization(role);
    // Only when something changed: redrawing the header would close its menus.
    if (name === shown.name && role === shown.role) {
      return;
    }
    shown = { ...shown, name, role };
    writeName();
    showAppHeader(header, {
      session: app.session,
      organizations: app.organizations.map((listed) => (listed.id === shown.id ? shown : listed)),
      organizationId: shown.id,
    });
    renderOrganizationNav(navigation, { organization: shown, current: 'settings' });
  }

  const details = createLoadedRegion({
    loadingLabel: 'Carregando os dados da organização',
    unavailableText: 'Os dados da organização não puderam ser lidos agora.',
    read: (signal) => readOrganization(scope, { signal }),
    accepts(answer) {
      const { name, slug } = /** @type {OrganizationVersion} */ (answer).value ?? {};
      return typeof name === 'string' && typeof slug === 'string';
    },
    draw(/** @type {OrganizationVersion} */ read) {
      adopt(read);
      const { name, slug, status, role } = read.value;
      return [
        el('dl', { className: 'nx-detail-list' }, [
          detailItem('Nome', name),
          detailItem('Identificador', el('span', { className: 'nx-code', text: slug })),
          detailItem('Situação', organizationStatusBadge(status)),
          detailItem('Seu papel', describeRole(role).label),
          // The value integrations put in the path of their requests, and what support asks for.
          detailItem(
            'Código para integrações',
            el('span', { className: 'nx-code', text: organization.id }),
          ),
        ]),
      ];
    },
    page,
  });

  /**
   * Asks for the new name and saves it on the version on screen.
   *
   * The field has no `maxlength`: the browser counts what was typed before the spaces are
   * normalized, and in units a person does not count in, so it would cut in silence a pasted name
   * that fits. A name that is too long is said to be, as in the creation of an organization.
   */
  function askName() {
    if (version === null) {
      return;
    }
    const name = textField({
      idPrefix: 'organization',
      name: 'name',
      label: 'Nome',
      help: `Até ${NAME_MAX_LENGTH} caracteres. Todas as pessoas da organização passam a ver o nome novo.`,
      attrs: { autocomplete: 'off' },
    });
    openEditDialog({
      page,
      title: 'Alterar o nome da organização',
      subject: 'esta organização',
      fields: [
        {
          ...name,
          name: 'name',
          currentLabel: 'Nome atual',
          read: () => normalizeName(name.input.value),
          show: (value) => (name.input.value = value),
          describe: (value) => value,
        },
      ],
      opened: version,
      editableOf: (current) => ({ name: normalizeName(current.name) }),
      validate(values) {
        const problem = organizationNameProblem(/** @type {string} */ (values.name));
        return /** @type {Record<string, string>} */ (problem ? { name: problem } : {});
      },
      unchanged: 'O nome continua o mesmo. Escreva outro, ou cancele.',
      form: {
        fieldsByCode: NAME_FIELDS_BY_CODE,
        fieldMessages: NAME_FIELD_MESSAGES,
        messages: RENAME_MESSAGES,
      },
      readCurrent: () => readOrganization(scope),
      save: (changes, etag) =>
        renameOrganization(scope, /** @type {string} */ (changes.name), etag),
      onCurrent: (current) => details.show(current),
      onSaved(saved) {
        details.show(saved);
        showToast({ variant: 'success', title: 'Nome alterado', message: saved.value.name });
      },
    });
  }

  writeName();
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        eyebrow,
        el('h1', { className: 'nx-page-header__title', text: 'Configurações' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'Os dados que identificam a organização, para quem a administra.',
        }),
      ]),
    ]),
    el('div', { className: 'nx-split' }, [
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'organization-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('div', { className: 'nx-section-header' }, [
            el('h2', {
              className: 'card-title mb-0',
              text: 'Dados da organização',
              attrs: { id: 'organization-title' },
            }),
            rename,
          ]),
          details.element,
        ]),
      ]),
      el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'changes-title' } }, [
        el('h2', {
          className: 'nx-note__title',
          text: 'O que pode mudar',
          attrs: { id: 'changes-title' },
        }),
        el('ul', { className: 'nx-note__list' }, [
          el('li', {
            text: 'O nome: só quem é proprietário altera. A mudança fica registrada na auditoria.',
          }),
          el('li', { text: 'O identificador: foi definido na criação e não muda.' }),
          el('li', {
            text: 'A situação: só a equipe que opera o Nexus suspende ou reativa uma organização.',
          }),
        ]),
      ]),
    ]),
  );
  details.open();
}

/**
 * Decides which state the page starts in and draws it.
 *
 * Nothing is requested for an address that names no organization of this person, for a suspended
 * one, or for a role that does not administer it.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} app the session and the person's
 *   organizations
 * @param {string | null} organizationId the identifier in the address, already checked for form
 * @returns {void}
 */
function start(app, organizationId) {
  const organization = app.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (!canOpenSettings(organization.role)) {
    document.title = `Configurações · ${organization.name} · Nexus`;
    showContent(
      content,
      roleWithoutAccess({
        organization,
        title: 'Seu papel não dá acesso às configurações',
        whoHas: `Em ${organization.name}, as configurações são de quem é proprietário ou administrador. O nome e o identificador da organização estão na visão geral.`,
      }),
    );
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showSettings({ app, organization, scope });
}

const organizationId = organizationInAddress();
const app = await openAppPage({ header, content, organizationId, navigation, section: 'settings' });
if (app) {
  start(app, organizationId);
}
