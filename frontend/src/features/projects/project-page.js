/**
 * One project of an organization (`/project?organization=<id>&project=<id>`).
 *
 * What the page shows and what each role does with it:
 *
 *   project       name, status, description and dates. A proprietário, an administrador or a
 *                 gestor edits the name and the description and archives the project.
 *   tasks         what is to be done, as a board or as a list (task-section.js). The same roles
 *                 create, edit and assign tasks; a membro changes the state of their own.
 *   participants  who takes part in the project (participant-list.js). The same roles add and
 *                 remove participants.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * the project routes of the organization (projects-api.js). States of the page:
 *
 *   loading            the skeleton already in the document;
 *   content            the project, its tasks and its participants;
 *   project not found  the address names no project this person is answered. The same state for
 *                      a project that does not exist, one of another organization and one the
 *                      role does not read, because the API answers the three alike;
 *   suspended          the organization is suspended: named, explained, nothing else shown;
 *   not found          the address names no organization of this person;
 *   error              the project could not be read, with a way to try again.
 *
 * Rules that matter when changing this:
 *
 * - A project carries a version. The page keeps the project next to the tag of the version it
 *   read, and every change names that tag (`If-Match`). When somebody else changed the project
 *   in between, the API refuses with `412` and the change is NOT applied. From there:
 *     - an edition keeps everything the person typed, shows what changed and lets them review it
 *       before saving again (edit-dialog.js, which also sends only the fields they changed);
 *     - an archiving is not repeated: the page shows the current version and the person decides
 *       again.
 *   Nothing is ever sent again by the page on its own.
 * - Archiving cannot be undone and makes the project read-only; it is confirmed first, with that
 *   said in the question. An archived project offers no change at all.
 * - What is offered follows the person's role (permissions.js) and is a courtesy; the backend
 *   judges each request, and every refusal is handled here.
 * - After a change the project is read again, and the tasks and the participants after it, in
 *   that order: what an entry of either offers depends on the status of the project.
 * - The project, or the organization, may stop being shown while the page is open
 *   (organization-page-host.js): the project was removed from this person's reach, the
 *   organization was suspended, the person left it.
 * - Names and descriptions are data typed by people, written as text everywhere.
 */
import { Archive, ArrowLeft, Pencil, SearchX } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { createPeopleDirectory } from '../../shared/api/people-directory.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { openEditDialog } from '../../shared/components/edit-dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { errorState } from '../../shared/components/error-state.js';
import { textAreaField, textField } from '../../shared/components/fields.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { showToast } from '../../shared/components/toast.js';
import {
  organizationInAddress,
  projectInAddress,
  projectsAddress,
} from '../../shared/utils/app-routes.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { normalizeName } from '../../shared/utils/names.js';
import { canListCollaborators, canManageProject } from '../../shared/utils/permissions.js';
import { createParticipantList } from './participant-list.js';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  PROJECT_NOT_FOUND_CODE,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  statusBadge,
} from './project-view.js';
import { archiveProject, readProject, updateProject } from './projects-api.js';
import { createTaskSection } from './task-section.js';

/** @typedef {import('./projects-api.js').Project} Project */

const content = /** @type {HTMLElement} */ (document.getElementById('project-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as project.html declares it. */
const PAGE_TITLE = document.title;

/**
 * The editable fields of a project as the form reads them back.
 *
 * The version the person started from and the one a refusal brings are compared with what is in
 * the form, and the form trims a little more than the API does (a non-breaking space at the end
 * of a pasted text is one it removes and the API keeps). Compared raw, a field nobody touched
 * would look edited, and saving would overwrite with it what somebody else wrote there.
 *
 * @param {Project} project the project as the API answered it
 * @returns {{ name: string, description: string | null }}
 */
const editableOf = (project) => ({
  name: normalizeName(project.name),
  description: normalizeDescription(project.description),
});

/**
 * Texts for the refusals of an edition, by error code. The refusal of a version that is no longer
 * the current one points at what the dialog shows under it (the current version).
 */
const EDIT_MESSAGES = {
  ...PROJECT_MESSAGES,
  'project.version_mismatch': {
    title: 'O projeto mudou enquanto você editava',
    message: 'Suas alterações ainda não foram salvas. Veja abaixo o que mudou antes de salvar.',
  },
};

/**
 * What the person is told when the project changed between what they saw and their archiving.
 * True whether or not the current version could be read afterwards.
 */
const ARCHIVE_MESSAGES = {
  'project.version_mismatch': {
    title: 'O projeto mudou antes do arquivamento',
    message:
      'Outra pessoa alterou este projeto, e ele não foi arquivado. Confira a versão atual e arquive de novo se ainda fizer sentido.',
  },
};

/** The link back to the list of projects of the organization. */
const projectsLink = (organizationId, className, text) =>
  el('a', { className, text, attrs: { href: projectsAddress(organizationId) } });

/**
 * The state for an address that names no project this person is answered.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization the
 *   organization on screen
 * @returns {Node[]} what the page shows, with its title as the main heading
 */
function projectNotFound(organization) {
  document.title = `Projeto · ${organization.name} · Nexus`;
  return [
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: SearchX,
          title: 'Não encontramos este projeto',
          description:
            'O endereço pode estar incompleto, o projeto pode não existir ou você pode não participar dele.',
          actions: [projectsLink(organization.id, 'btn btn-secondary', 'Ver os projetos')],
          headingLevel: 1,
        }),
      ]),
    ]),
  ];
}

/**
 * Draws the page of a project that was read.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the parts ask of the page
 * @param {{ value: Project, etag: string }} context.first the project as it was first read
 * @param {(parts: { reload: () => Promise<void>, cancel: () => void }) => void} context.attach
 *   hands the page how to read the project again and how to drop what is in flight
 * @returns {void}
 */
function showProject({ session, organization, scope, page, first, attach }) {
  /** The project and the tag of the version on screen; replaced together, by every read. */
  let { value: project, etag } = first;
  const projectId = project.id;
  const manages = canManageProject(organization.role);
  const latest = createLatestOnly();

  // The parts of the summary are created once and updated in place: a control that holds the
  // keyboard focus is not replaced by a read that changed nothing about it.
  const title = el('h1', { className: 'nx-page-header__title' });
  const facts = el('div', { className: 'nx-project__facts' });
  const description = el('div', { className: 'nx-project__description' });
  const archivedNote = el(
    'section',
    { className: 'nx-note', attrs: { 'aria-labelledby': 'archived-title', hidden: true } },
    [
      el('h2', {
        className: 'nx-note__title',
        text: 'Projeto arquivado',
        attrs: { id: 'archived-title' },
      }),
      el('p', {
        className: 'nx-note__text',
        text: 'Este projeto fica só para consulta: nada nele pode ser alterado, e ele não conta no limite de projetos ativos do plano. O arquivamento não pode ser desfeito.',
      }),
    ],
  );
  const edit = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(Pencil),
      el('span', { text: 'Editar' }),
    ])
  );
  const archive = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-outline-danger', attrs: { type: 'button' } }, [
      icon(Archive),
      el('span', { text: 'Arquivar' }),
    ])
  );
  const actions = el('div', { className: 'nx-page-header__actions' }, [edit, archive]);

  const directory = createPeopleDirectory({
    scope,
    session,
    offered: canListCollaborators(organization.role),
    leavesPage: page.leavesPage,
  });
  const participants = createParticipantList({
    session,
    organization,
    scope,
    page,
    directory,
    project: () => project,
  });
  const addParticipants = manages ? participants.addButton('btn btn-secondary') : null;
  const tasks = createTaskSection({
    session,
    organization,
    scope,
    page,
    directory,
    project: () => project,
  });
  /** Everything that changes the project or what is in it, outside the entries of the lists. */
  const controls = [actions, tasks.create, addParticipants].filter((control) => control !== null);

  /** The description on screen; undefined until the first one is drawn. */
  let shownDescription = /** @type {string | null | undefined} */ (undefined);

  /**
   * Writes the project on screen from what was last read.
   *
   * It is in the region of the page that announces its content, so it is called only when the
   * project changed, and the description, which may be long, is written only when it is another
   * one: a screen reader would read again, unasked, what the person already heard.
   */
  function drawSummary() {
    const active = project.status === 'ACTIVE';
    // The name was typed by a person: written as text everywhere.
    document.title = `${project.name} · ${organization.name} · Nexus`;
    title.textContent = project.name;
    render(
      facts,
      statusBadge(project.status),
      metaLine([
        dated('Criado em', project.createdAt),
        project.updatedAt !== project.createdAt && dated('Atualizado em', project.updatedAt),
      ]),
    );
    const text = typeof project.description === 'string' ? project.description || null : null;
    if (text !== shownDescription) {
      shownDescription = text;
      render(
        description,
        text === null
          ? el('p', { className: 'text-secondary mb-0', text: 'Este projeto não tem descrição.' })
          : el('p', { className: 'nx-project__description-text', text }),
      );
    }
    archivedNote.hidden = active;
    // An archived project offers no change. The control that held the focus leaves with the
    // others: the focus goes to the main region instead of falling to the document.
    const offered = manages && active;
    const heldFocus =
      !offered && controls.some((control) => control.contains(document.activeElement));
    for (const control of controls) {
      control.hidden = !offered;
    }
    if (heldFocus) {
      content.closest('main')?.focus({ preventScroll: true });
    }
    tasks.showProject();
  }

  /**
   * Puts on screen a version of the project that a change or a refusal brought.
   *
   * @param {{ value: Project, etag: string }} read the project and the tag of that version
   */
  function showVersion(read) {
    ({ value: project, etag } = read);
    drawSummary();
  }

  /**
   * Reads the project again and, after it, its tasks and its participants.
   *
   * The order matters: what an entry of either offers depends on the status of the project, so
   * they are redrawn only once the project on screen is the current one.
   *
   * @returns {Promise<boolean>} whether the project on screen is now the one just read; false
   *   when the read failed (the person was told), was replaced by a newer one, or ended the page
   */
  async function reload() {
    let current = false;
    try {
      const read = await latest.run((signal) => readProject(scope, projectId, { signal }));
      // The tag names the version: with the same one there is nothing new to write.
      const changed = read.etag !== etag;
      ({ value: project, etag } = read);
      if (changed) {
        drawSummary();
      }
      current = true;
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return false;
      }
      if (!isAnnouncedSessionLoss(error)) {
        // The project stays as it was read before, and the person is told it may be old.
        const { message } = describeError(error);
        showToast({
          variant: 'danger',
          title: 'O projeto não pôde ser atualizado',
          message: `O que está na tela pode estar desatualizado. ${message}`,
        });
      }
    }
    if (!page.hasLeft()) {
      tasks.refresh();
      participants.refresh();
    }
    return current;
  }
  attach({
    reload: async () => void (await reload()),
    cancel() {
      latest.cancel();
      tasks.cancel();
      participants.cancel();
    },
  });

  /** Asks for the new name and description of the project and saves them. */
  function askEdition() {
    const name = textField({
      idPrefix: 'edit-project',
      name: 'name',
      label: 'Nome',
      help: `Até ${NAME_MAX_LENGTH} caracteres.`,
      attrs: { maxlength: NAME_MAX_LENGTH, autocomplete: 'off' },
    });
    const descriptionField = textAreaField({
      idPrefix: 'edit-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: `Até ${DESCRIPTION_MAX_LENGTH} caracteres. Deixe em branco para remover.`,
      attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
    });
    openEditDialog({
      page,
      title: 'Editar projeto',
      subject: 'este projeto',
      fields: [
        {
          ...name,
          name: 'name',
          currentLabel: 'Nome atual',
          read: () => normalizeName(name.input.value),
          show: (value) => (name.input.value = value),
          describe: (value) => value,
        },
        {
          ...descriptionField,
          name: 'description',
          currentLabel: 'Descrição atual',
          read: () => normalizeDescription(descriptionField.input.value),
          show: (value) => (descriptionField.input.value = value ?? ''),
          describe: (value) => value ?? 'Sem descrição',
        },
      ],
      opened: { value: project, etag },
      editableOf,
      validate(values) {
        const problems = /** @type {Record<string, string>} */ ({});
        const nameIssue = nameProblem(values.name);
        if (nameIssue) {
          problems.name = nameIssue;
        }
        const descriptionIssue = descriptionProblem(values.description);
        if (descriptionIssue) {
          problems.description = descriptionIssue;
        }
        return problems;
      },
      unchanged: 'Nada foi alterado. Mude o nome ou a descrição, ou cancele.',
      form: { fieldsByCode: PROJECT_FIELDS_BY_CODE, messages: EDIT_MESSAGES },
      readCurrent: () => readProject(scope, projectId),
      save: (changes, version) => updateProject(scope, projectId, changes, version),
      closedNote: (current) =>
        current.status === 'ARCHIVED'
          ? 'O projeto foi arquivado por outra pessoa e não pode mais ser alterado.'
          : null,
      onCurrent: showVersion,
      onRefused(error) {
        if (error.code === 'project.archived') {
          // Somebody archived the project meanwhile. The page behind the dialog says so at once;
          // the dialog stays, with what was typed, until the person closes it.
          void reload();
        }
      },
      onSaved(saved) {
        showVersion(saved);
        showToast({ variant: 'success', title: 'Projeto atualizado' });
      },
    });
  }

  /**
   * Tells the person why the project was not archived.
   *
   * A version that is no longer the current one is never answered by archiving again: the page
   * reads the current version and says what it shows. When what somebody else did was archiving
   * the project, that is said as it is, not as a failure of what the person wanted.
   *
   * @param {unknown} error what the request threw
   */
  async function reportArchivingFailure(error) {
    if (!(error instanceof ApiError && error.status === 412)) {
      page.reportFailure(error, PROJECT_MESSAGES);
      return;
    }
    const current = await reload();
    if (page.hasLeft()) {
      return;
    }
    if (current && project.status === 'ARCHIVED') {
      showToast({
        variant: 'info',
        title: 'O projeto já estava arquivado',
        message: 'Outra pessoa arquivou este projeto antes de você. Ele fica só para consulta.',
      });
      return;
    }
    showToast({ variant: 'danger', ...ARCHIVE_MESSAGES['project.version_mismatch'] });
  }

  /** Confirms and carries out the archiving of the project. */
  async function askArchiving() {
    const confirmed = await confirmAction({
      title: `Arquivar o projeto ${project.name}?`,
      message:
        'O projeto passa a ser só para consulta: nada nele poderá ser alterado, nem as tarefas nem os participantes. Ele deixa de contar no limite de projetos ativos do plano. O arquivamento não pode ser desfeito.',
      confirmLabel: 'Arquivar projeto',
      destructive: true,
    });
    if (!confirmed) {
      return;
    }
    const { name: archivedName } = project;
    const archived = await attempt(
      archive,
      // The tag of the version on screen when the person confirmed: a project somebody changed
      // in between is not archived, and the person sees the current version first.
      () => archiveProject(scope, projectId, etag),
      reportArchivingFailure,
    );
    if (!archived) {
      return;
    }
    showToast({
      variant: 'success',
      title: 'Projeto arquivado',
      message: `${archivedName} agora fica só para consulta.`,
    });
    page.refresh();
  }

  edit.addEventListener('click', askEdition);
  archive.addEventListener('click', askArchiving);

  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow' }, [
          el(
            'a',
            { className: 'nx-back-link', attrs: { href: projectsAddress(organization.id) } },
            [icon(ArrowLeft), el('span', { text: `Projetos de ${organization.name}` })],
          ),
        ]),
        title,
        facts,
      ]),
      manages && actions,
    ]),
    archivedNote,
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'description-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Descrição',
          attrs: { id: 'description-title' },
        }),
        description,
      ]),
    ]),
    tasks.element,
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'participants-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('div', { className: 'nx-section-header' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Participantes',
            attrs: { id: 'participants-title' },
          }),
          addParticipants,
        ]),
        participants.element,
      ]),
    ]),
  );
  drawSummary();
  tasks.open();
  participants.open();
}

/**
 * Decides which state the page starts in and draws it.
 *
 * The organization comes from the list read when the page opened, so nothing is requested for an
 * address that names no organization of this person or for a suspended one. The project is then
 * read; the refusals of that read lead to the same states a refusal leads to later.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} appPage the session and the
 *   person's organizations
 * @param {string | null} organizationId the organization in the address, checked for form
 * @param {string | null} projectId the project in the address, checked for form
 * @returns {Promise<void>}
 */
async function start(appPage, organizationId, projectId) {
  const organization = appPage.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (projectId === null) {
    showContent(content, ...projectNotFound(organization));
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });

  // What the project asks of the page once it is on screen; empty until then.
  let parts = { reload: () => Promise.resolve(), cancel: () => {} };
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'projects',
    organization,
    pageTitle: PAGE_TITLE,
    refresh: () => void parts.reload(),
    cancel: () => parts.cancel(),
    exit: {
      matches: (error) => error.code === PROJECT_NOT_FOUND_CODE,
      state: () => projectNotFound(organization),
    },
  });

  let first;
  try {
    first = await readProject(scope, projectId);
  } catch (error) {
    if (isCancellation(error) || page.leavesPage(error)) {
      return;
    }
    showContent(
      content,
      errorState(error, {
        headingLevel: 1,
        onRetry: () => window.location.reload(),
        actions: [projectsLink(organization.id, 'btn btn-secondary', 'Ver os projetos')],
      }),
    );
    return;
  }
  showProject({
    session: appPage.session,
    organization,
    scope,
    page,
    first,
    attach(attached) {
      parts = attached;
    },
  });
}

const organizationId = organizationInAddress();
const appPage = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'projects',
});
if (appPage) {
  await start(appPage, organizationId, projectInAddress());
}
