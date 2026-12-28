/**
 * One project of an organization (`/project?organization=<id>&project=<id>`).
 *
 * What the page shows and what each role does with it:
 *
 *   project       name, status, description and dates. A proprietário, an administrador or a
 *                 gestor edits the name and the description and archives the project.
 *   participants  who takes part in the project (participant-list.js). The same roles add and
 *                 remove participants.
 *
 * The tasks of the project have no screen yet; the page says so instead of showing nothing.
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * the project routes of the organization (projects-api.js). States of the page:
 *
 *   loading            the skeleton already in the document;
 *   content            the project and its participants;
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
 *     - an edition keeps everything the person typed, reads the current version, shows what
 *       changed, and brings up to date only the fields the person had not touched
 *       (version-merge.js). For a field both changed, the dialog keeps what the person wrote
 *       and shows the current value above the fields; only a second, deliberate save replaces
 *       the other person's value;
 *     - an archiving is not repeated: the page shows the current version and the person decides
 *       again.
 *   Nothing is ever sent again by the page on its own.
 * - An edition sends only the fields the person changed, so a field they did not touch can never
 *   overwrite what somebody else did to it.
 * - Archiving cannot be undone and makes the project read-only; it is confirmed first, with that
 *   said in the question. An archived project offers no change at all.
 * - What is offered follows the person's role (permissions.js) and is a courtesy; the backend
 *   judges each request, and every refusal is handled here.
 * - After a change the project is read again and the participants after it, in that order: what
 *   a participant entry offers depends on the status of the project.
 * - The project, or the organization, may stop being shown while the page is open
 *   (organization-page-host.js): the project was removed from this person's reach, the
 *   organization was suspended, the person left it.
 * - Names and descriptions are data typed by people, written as text everywhere.
 */
import { Archive, ArrowLeft, Pencil, SearchX } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { attempt, openChangeDialog } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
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
import { canListCollaborators, canManageProject } from '../../shared/utils/permissions.js';
import { changedFields, mergeWithCurrent } from '../../shared/utils/version-merge.js';
import { createParticipantList } from './participant-list.js';
import { createPeopleDirectory } from './people-directory.js';
import {
  DESCRIPTION_MAX_LENGTH,
  NAME_MAX_LENGTH,
  PROJECT_FIELDS_BY_CODE,
  PROJECT_MESSAGES,
  PROJECT_NOT_FOUND_CODE,
  descriptionProblem,
  nameProblem,
  normalizeDescription,
  normalizeName,
  statusBadge,
} from './project-view.js';
import { archiveProject, readProject, updateProject } from './projects-api.js';

/** @typedef {import('./projects-api.js').Project} Project */

const content = /** @type {HTMLElement} */ (document.getElementById('project-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as project.html declares it. */
const PAGE_TITLE = document.title;

/** The fields of a project that a person edits, in the order of the form. */
const EDITABLE_FIELDS = /** @type {Array<'name' | 'description'>} */ (['name', 'description']);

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

/** How each editable field is called in a sentence about the current version. */
const FIELD_LABELS = { name: 'Nome atual', description: 'Descrição atual' };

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
      !offered &&
      (actions.contains(document.activeElement) ||
        Boolean(addParticipants?.contains(document.activeElement)));
    actions.hidden = !offered;
    if (addParticipants) {
      addParticipants.hidden = !offered;
    }
    if (heldFocus) {
      content.closest('main')?.focus({ preventScroll: true });
    }
  }

  /**
   * Reads the project again and, after it, its participants.
   *
   * The order matters: what an entry of the participants offers depends on the status of the
   * project, so the list is redrawn only once the project on screen is the current one.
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
      participants.refresh();
    }
    return current;
  }
  attach({
    reload: async () => void (await reload()),
    cancel() {
      latest.cancel();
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
      attrs: { maxlength: NAME_MAX_LENGTH, autocomplete: 'off', value: project.name },
    });
    const descriptionField = textAreaField({
      idPrefix: 'edit-project',
      name: 'description',
      label: 'Descrição (opcional)',
      help: `Até ${DESCRIPTION_MAX_LENGTH} caracteres. Deixe em branco para remover.`,
      attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
    });
    descriptionField.input.value = project.description ?? '';

    /** The version this form works on; replaced when the API says there is a newer one. */
    let base = editableOf(project);
    let baseEtag = etag;
    /** What is in the form now, as the API would store it. */
    const typed = () => ({
      name: normalizeName(name.input.value),
      description: normalizeDescription(descriptionField.input.value),
    });
    // Where the current version is shown after a refusal; empty until then.
    const currentVersion = el('div', { className: 'nx-version-notice', attrs: { hidden: true } });

    /**
     * Shows what the current version holds, after the API refused the one the form was on.
     *
     * @param {ReturnType<typeof mergeWithCurrent<{ name: string, description: string | null }>>} merge
     *   what became of each field
     * @param {Project} current the project as it is now; `base` already holds its values
     */
    function showCurrentVersion(merge, current) {
      if (current.status === 'ARCHIVED') {
        render(
          currentVersion,
          el('p', {
            text: 'O projeto foi arquivado por outra pessoa e não pode mais ser alterado. O que você escreveu continua nos campos, para copiar se precisar.',
          }),
        );
      } else if (merge.conflicts.length > 0) {
        const useCurrent = /** @type {HTMLButtonElement} */ (
          el('button', {
            className: 'btn btn-sm btn-secondary',
            text: 'Usar a versão atual',
            attrs: { type: 'button' },
          })
        );
        useCurrent.addEventListener('click', () => {
          name.input.value = base.name;
          descriptionField.input.value = base.description ?? '';
          render(
            currentVersion,
            el('p', {
              text: 'Os campos agora mostram a versão atual do projeto. O que você tinha escrito foi descartado.',
            }),
          );
          name.input.focus();
        });
        render(
          currentVersion,
          el('p', {
            text: 'Outra pessoa alterou o mesmo que você. O que você escreveu continua nos campos, e a versão atual é esta:',
          }),
          el(
            'dl',
            { className: 'nx-detail-list' },
            merge.conflicts.map(({ field, theirs }) =>
              el('div', {}, [
                el('dt', { className: 'nx-detail-list__term', text: FIELD_LABELS[field] }),
                el('dd', {
                  className: 'nx-detail-list__value nx-version-notice__value',
                  text: theirs === null ? 'Sem descrição' : String(theirs),
                }),
              ]),
            ),
          ),
          merge.adopted.length > 0 &&
            el('p', {
              text: 'Os campos em que você não tinha mexido agora mostram a versão atual.',
            }),
          el('p', {
            text: 'Salvar de novo substitui a versão atual pelo que você escreveu.',
          }),
          useCurrent,
        );
      } else if (
        Object.keys(changedFields({ fields: EDITABLE_FIELDS, base, typed: merge.values }))
          .length === 0
      ) {
        // Both arrived at the same values: saving again would send nothing.
        render(
          currentVersion,
          el('p', {
            text: 'Outra pessoa já salvou exatamente o que você escreveu. Não há nada a salvar: feche esta janela.',
          }),
        );
      } else if (merge.adopted.length > 0) {
        render(
          currentVersion,
          el('p', {
            text: 'Outra pessoa alterou este projeto. Os campos em que você não tinha mexido agora mostram a versão atual: confira e salve de novo.',
          }),
        );
      } else {
        render(
          currentVersion,
          el('p', {
            text: 'Outra pessoa alterou este projeto, sem mudar o que você editou. Confira e salve de novo.',
          }),
        );
      }
      currentVersion.hidden = false;
    }

    /**
     * Brings the form, and the page behind it, up to the version in force after a `412`.
     *
     * Rejects with what the read threw when the current version cannot be read: the dialog then
     * reports that failure, and the next save meets the same `412` and comes back here.
     *
     * @param {{ name: string, description: string | null }} values what the person had typed
     */
    async function adoptCurrentVersion(values) {
      const read = await readProject(scope, projectId);
      const current = editableOf(read.value);
      const merge = mergeWithCurrent({ fields: EDITABLE_FIELDS, base, typed: values, current });
      base = current;
      baseEtag = read.etag;
      // The page behind the dialog moves to the same version, so nothing on screen is older
      // than what the dialog is about to compare against.
      ({ value: project, etag } = read);
      drawSummary();
      name.input.value = merge.values.name;
      descriptionField.input.value = merge.values.description ?? '';
      showCurrentVersion(merge, read.value);
    }

    openChangeDialog({
      page,
      title: 'Editar projeto',
      fields: [currentVersion, name.group, descriptionField.group],
      submitLabel: 'Salvar alterações',
      initialFocus: name.input,
      form: {
        validate() {
          const values = typed();
          const problems = /** @type {Record<string, string>} */ ({});
          const nameIssue = nameProblem(values.name);
          if (nameIssue) {
            problems.name = nameIssue;
          }
          const descriptionIssue = descriptionProblem(values.description);
          if (descriptionIssue) {
            problems.description = descriptionIssue;
          }
          const changes = changedFields({ fields: EDITABLE_FIELDS, base, typed: values });
          if (Object.keys(problems).length === 0 && Object.keys(changes).length === 0) {
            // Named for no field on purpose: it is about the form as a whole.
            problems.unchanged = 'Nada foi alterado. Mude o nome ou a descrição, ou cancele.';
          }
          return problems;
        },
        fieldsByCode: PROJECT_FIELDS_BY_CODE,
        messages: EDIT_MESSAGES,
      },
      async send() {
        const values = typed();
        // Only what the person changed: a field left alone cannot overwrite somebody's change.
        const changes = changedFields({ fields: EDITABLE_FIELDS, base, typed: values });
        try {
          return await updateProject(scope, projectId, changes, baseEtag);
        } catch (error) {
          if (error instanceof ApiError && error.status === 412) {
            await adoptCurrentVersion(values);
          } else if (error instanceof ApiError && error.code === 'project.archived') {
            // Somebody archived the project meanwhile. The page behind the dialog says so at
            // once; the dialog stays, with what was typed, until the person closes it.
            void reload();
          }
          throw error;
        }
      },
      onDone(saved, { dialog }) {
        ({ value: project, etag } = saved);
        drawSummary();
        showToast({ variant: 'success', title: 'Projeto atualizado' });
        dialog.close();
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
    el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'tasks-title' } }, [
      el('h2', { className: 'nx-note__title', text: 'Tarefas', attrs: { id: 'tasks-title' } }),
      el('p', {
        className: 'nx-note__text',
        text: 'A tela de tarefas deste projeto ainda está sendo construída. As tarefas que já existem estão preservadas e seguem as regras de cada papel.',
      }),
    ]),
  );
  drawSummary();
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
