/**
 * The projects of one organization (`/projects?organization=<id>`).
 *
 * Two parts and one change:
 *
 *   list    the projects the person is answered, newest first, active and archived together,
 *           each one a link to its page. A proprietário and an administrador are answered every
 *           project; the other roles, the ones they participate in. The contract has no filter
 *           and no search, so the page offers none.
 *   usage   the plan in force and how much of its limit of active projects is in use
 *           (plan-usage.js).
 *   create  a proprietário, an administrador or a gestor creates a project, in a dialog.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * the projects and usage routes of the organization (projects-api.js). States of the page:
 *
 *   loading        the skeleton already in the document;
 *   content        the list and the usage, each with its own loading, empty and error states;
 *   suspended      the organization is suspended: named, explained, nothing else shown;
 *   not found      the address names no organization of this person.
 *
 * Rules that matter when changing this:
 *
 * - What is offered follows the person's role (permissions.js), read from the list of their
 *   organizations when the page opened. That is a courtesy and never a control: the backend
 *   judges each request with the role in force at that moment, and every refusal is handled here.
 * - The limit of the plan is enforced by the backend, under a lock, when a project is created.
 *   The page never decides that a creation will be refused: the numbers on screen may be old, so
 *   the creation is always offered to who may create, and the refusal (`409
 *   entitlements.quota_exceeded`) is explained where it happens, with what frees a slot.
 * - A creation is never repeated by the page. The route takes no idempotency key, so a creation
 *   that ended without an answer is reported as unknown and the list is read again, which is how
 *   the person finds out whether the project exists before creating it a second time.
 * - After a creation both parts are read again: the list has a new entry and the usage moved.
 * - The organization may stop being shown while the page is open (organization-page-host.js).
 * - Names and descriptions are data typed by people, written as text everywhere.
 */
import { FolderKanban, FolderPlus } from 'lucide';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { openChangeDialog } from '../../shared/components/change-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { textAreaField, textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { createPlanUsage } from '../../shared/components/plan-usage.js';
import { showToast } from '../../shared/components/toast.js';
import {
  NEW_MARK,
  organizationInAddress,
  projectAddress,
  takeAddressMark,
} from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { normalizeName } from '../../shared/utils/names.js';
import {
  canContractPlan,
  canCreateProject,
  readsAllProjects,
} from '../../shared/utils/permissions.js';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  statusBadge,
} from './project-view.js';
import { createProject, listProjects } from './projects-api.js';

/** @typedef {import('./projects-api.js').Project} Project */

const content = /** @type {HTMLElement} */ (document.getElementById('projects-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as projects.html declares it. */
const PAGE_TITLE = document.title;

/**
 * Texts for the refusals of a creation, by error code.
 *
 * The refusal for lack of a slot says what frees one. Contracting a plan belongs to the
 * proprietário, so only a proprietário is told about it, and told that it cannot be done in the
 * interface yet.
 *
 * @param {unknown} role the person's role in the organization
 */
const creationMessages = (role) => ({
  ...PROJECT_MESSAGES,
  'entitlements.quota_exceeded': {
    title: 'O plano não tem vaga para outro projeto ativo',
    message: canContractPlan(role)
      ? 'Nada foi criado. Arquive um projeto que não esteja mais em uso para liberar uma vaga. O plano PRO permite mais projetos ativos, e a contratação pelo Nexus ainda não está disponível.'
      : 'Nada foi criado. Arquive um projeto que não esteja mais em uso para liberar uma vaga.',
  },
  'authorization.permission_denied': {
    title: 'Seu papel não permite criar projetos',
    message:
      'Nada foi criado. O seu papel pode ter mudado: atualize a página para ver o que você pode fazer agora.',
  },
});

/**
 * Draws the page for an organization that can be shown.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showProjects({ organization, scope }) {
  const creates = canCreateProject(organization.role);
  const readsAll = readsAllProjects(organization.role);

  // What the parts ask of the page. Declared before them and using them: the functions only run
  // after both exist.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'projects',
    organization,
    pageTitle: PAGE_TITLE,
    refresh() {
      projects.refresh();
      usage.refresh();
    },
    cancel() {
      projects.cancel();
      usage.cancel();
    },
  });

  /** Asks for the name and the description of a new project and creates it. */
  function askCreation() {
    const name = textField({
      idPrefix: 'new-project',
      name: 'name',
      label: 'Nome',
      help: `Como a equipe chama este projeto. Até ${NAME_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: NAME_MAX_LENGTH, autocomplete: 'off' },
    });
    const description = textAreaField({
      idPrefix: 'new-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: `O que este projeto entrega. Até ${DESCRIPTION_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
    });
    openChangeDialog({
      page,
      title: 'Novo projeto',
      fields: [name.group, description.group],
      submitLabel: 'Criar projeto',
      initialFocus: name.input,
      form: {
        validate(values) {
          const problems = /** @type {Record<string, string>} */ ({});
          const nameIssue = nameProblem(normalizeName(values.get('name')));
          if (nameIssue) {
            problems.name = nameIssue;
          }
          const descriptionIssue = descriptionProblem(
            normalizeDescription(values.get('description')),
          );
          if (descriptionIssue) {
            problems.description = descriptionIssue;
          }
          return problems;
        },
        fieldsByCode: PROJECT_FIELDS_BY_CODE,
        messages: creationMessages(organization.role),
      },
      send: (values) =>
        createProject(scope, {
          name: normalizeName(values.get('name')),
          description: normalizeDescription(values.get('description')),
        }),
      onDone(created, { dialog }) {
        // The name is data; the toast writes its texts as text. The page of the list on screen
        // is read again when the dialog closes (change-dialog.js); the new project, the newest,
        // is on the first one.
        showToast({
          variant: 'success',
          title: 'Projeto criado',
          message:
            typeof created?.name === 'string'
              ? `${created.name} já está na lista de projetos.`
              : 'O projeto já está na lista de projetos.',
        });
        dialog.close();
      },
    });
  }

  /**
   * The button that starts a creation. A function, because it is shown in two places (the header
   * of the page and the empty list) and a node lives in one.
   *
   * @param {string} className classes of the button
   * @returns {HTMLButtonElement}
   */
  function createButton(className) {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', { className, attrs: { type: 'button' } }, [
        icon(FolderPlus),
        el('span', { text: 'Novo projeto' }),
      ])
    );
    button.addEventListener('click', askCreation);
    return button;
  }

  /**
   * Draws one project.
   *
   * @param {Project} project
   * @returns {HTMLElement}
   */
  function projectItem(project) {
    // The name leads to the project only when the answer carries an identifier with the form of
    // one: nothing else ever becomes part of an address.
    const name = isResourceId(project.id)
      ? el('a', {
          className: 'nx-project-list__link',
          text: project.name,
          attrs: { href: projectAddress(organization.id, project.id) },
        })
      : el('span', { text: project.name });
    return el('li', { className: 'nx-project-list__item' }, [
      el('div', { className: 'nx-project-list__body' }, [
        el('p', { className: 'nx-project-list__name' }, [name]),
        typeof project.description === 'string' && project.description
          ? el('p', { className: 'nx-project-list__description', text: project.description })
          : null,
        metaLine([dated('Criado em', project.createdAt)]),
      ]),
      el('div', { className: 'nx-project-list__aside' }, [statusBadge(project.status)]),
    ]);
  }

  const projects = pagedList({
    label: 'Projetos',
    loadingLabel: 'Carregando os projetos',
    className: 'nx-project-list',
    loadPage: ({ cursor, limit, signal }) => listProjects(scope, { cursor, limit, signal }),
    // A read may be what finds out that the organization was suspended or is no longer the
    // person's: the page then replaces its parts with that state.
    onFailure: page.leavesPage,
    renderItem: projectItem,
    renderEmpty: () =>
      creates
        ? emptyState({
            iconNode: FolderKanban,
            title: readsAll ? 'Nenhum projeto ainda' : 'Você ainda não participa de nenhum projeto',
            description: readsAll
              ? 'Crie o primeiro projeto desta organização e adicione as pessoas que vão participar dele.'
              : 'Crie um projeto, ou peça a quem conduz um projeto para adicionar você como participante.',
            actions: [createButton('btn btn-primary')],
          })
        : emptyState({
            iconNode: FolderKanban,
            title: 'Você ainda não participa de nenhum projeto',
            description:
              'Os projetos aparecem aqui quando quem conduz um deles adiciona você como participante.',
          }),
  });
  const usage = createPlanUsage({ organization, scope, page });
  usage.element.classList.add('nx-split__aside');
  const create = creates ? createButton('btn btn-primary') : null;

  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `Projetos · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Projetos' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: readsAll
            ? 'Todos os projetos desta organização, dos mais recentes aos mais antigos.'
            : 'Os projetos de que você participa nesta organização, dos mais recentes aos mais antigos.',
        }),
      ]),
      create,
    ]),
    // The usage comes first in the document: a narrow screen shows it above a list that may be
    // long, and a wide one beside the list (layout.css).
    el('div', { className: 'nx-split' }, [
      usage.element,
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'projects-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: readsAll ? 'Projetos da organização' : 'Seus projetos',
            attrs: { id: 'projects-title' },
          }),
          projects.element,
        ]),
      ]),
    ]),
  );
  projects.open();
  usage.open();
  // A shortcut of another page asked for the creation. The mark leaves the address even when the
  // role does not create, and the button takes the focus first: the dialog gives it back there.
  if (takeAddressMark(NEW_MARK) && create) {
    create.focus();
    create.click();
  }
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
  showProjects({ organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'projects',
});
if (page) {
  start(page, organizationId);
}
