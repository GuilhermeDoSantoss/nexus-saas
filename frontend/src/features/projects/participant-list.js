/**
 * The participants of the project on screen: who takes part in it, and the two changes a
 * proprietário, an administrador or a gestor makes to them.
 *
 * Part of the project page (project-page.js), which explains the rules the page follows. What is
 * specific to this part:
 *
 * - The API answers a participant as an identifier and a date. The names come from the directory
 *   of the page (people-directory.js) and are a courtesy: a person the directory cannot name is
 *   shown by the end of the identifier, and the list says why when there is a reason (the role
 *   of leitor is not answered names; a read of the names failed).
 * - Adding is choosing among the people of the organization, in a dialog that stays open so that
 *   several people can be added one after the other. Adding who already participates changes
 *   nothing (the API says so), and the dialog marks who already does when it could read the
 *   whole list of participants.
 * - Removing is confirmed first, with its consequence in the question: the tasks the person had
 *   in this project lose their assignee, in the same transaction.
 * - A person may remove themselves. A gestor who does is no longer answered the project, so the
 *   browser leaves for the list of projects; a proprietário or an administrador keeps reading it.
 * - An archived project is read-only: its participants are listed and nothing is offered.
 */
import { UserPlus, Users } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { openDialog } from '../../shared/components/dialog.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { dated, metaLine } from '../../shared/components/meta-line.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { personEntry } from '../../shared/components/person-entry.js';
import { showToast } from '../../shared/components/toast.js';
import { projectsAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { canManageProject } from '../../shared/utils/permissions.js';
import { PROJECT_MESSAGES } from './project-view.js';
import {
  LARGEST_PAGE,
  addParticipant,
  listCollaborators,
  listParticipants,
  removeParticipant,
} from './projects-api.js';

/** @typedef {import('./projects-api.js').Participant} Participant */
/** @typedef {import('./projects-api.js').Collaborator} Collaborator */
/** @typedef {import('./projects-api.js').Project} Project */

/**
 * How many pages of participants the dialog of an addition reads to know who already takes part:
 * with the largest page the API answers, a thousand people. Past that the dialog marks nobody,
 * and adding who already participates still changes nothing.
 */
const MOST_PARTICIPANT_PAGES = 10;

/** What the list says above itself, by what the directory could do (people-directory.js). */
const DIRECTORY_NOTES = {
  'not-offered':
    'Com o papel de leitor, você vê cada participante pelo final do identificador: os nomes das pessoas são exibidos aos demais papéis.',
  unavailable:
    'Os nomes não puderam ser carregados agora: cada pessoa aparece pelo final do identificador. Atualize a página para tentar de novo.',
};

/**
 * Creates the participants list of the page.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the list asks of the page
 * @param {import('./people-directory.js').PeopleDirectory} context.directory the names of the
 *   people of the organization
 * @param {() => Project} context.project the project as the page last read it; asked every time,
 *   because the page reads it again after each change
 * @returns {{
 *   element: HTMLElement,
 *   addButton: (className: string) => HTMLButtonElement,
 *   open: () => void,
 *   refresh: () => void,
 *   cancel: () => void,
 * }} `element` holds the list on screen; `addButton` creates the control that starts an addition;
 *   `open` starts the list, `refresh` reads its page again, `cancel` drops what is in flight
 */
export function createParticipantList({ session, organization, scope, page, directory, project }) {
  const manages = canManageProject(organization.role);
  /** Whether the project accepts changes now: an archived one is read-only. */
  const editable = () => manages && project().status === 'ACTIVE';
  const projectId = () => project().id;

  /** The line above the list that explains entries without a name; hidden when all is well. */
  const note = el('p', { className: 'nx-people__note', attrs: { hidden: true } });
  const showNote = () => {
    const text = DIRECTORY_NOTES[/** @type {keyof typeof DIRECTORY_NOTES} */ (directory.state())];
    note.textContent = text ?? '';
    note.hidden = !text;
  };

  /**
   * Confirms and carries out the removal of a participant.
   *
   * @param {Participant} participant the participant, as the list answered it
   * @param {HTMLButtonElement} button the control that was activated
   */
  async function askRemoval(participant, button) {
    const self = participant.identityId === session.identityId;
    const name = directory.nameOf(participant.identityId);
    const { name: projectName } = project();
    // A gestor reads only the projects they participate in: leaving this one takes it away.
    const losesProject = self && organization.role === 'MANAGER';
    const confirmed = await confirmAction(
      self
        ? {
            title: `Sair do projeto ${projectName}?`,
            message: losesProject
              ? 'Você deixa de participar deste projeto, e as tarefas atribuídas a você nele ficam sem responsável. Com o papel de gestor, você deixa de ver o projeto: para voltar, outra pessoa precisa adicionar você.'
              : 'Você deixa de participar deste projeto, e as tarefas atribuídas a você nele ficam sem responsável. Você continua a ver o projeto, porque o seu papel lê todos os projetos da organização.',
            confirmLabel: 'Sair do projeto',
            destructive: true,
          }
        : {
            title: `Remover ${name} do projeto?`,
            message:
              'A pessoa deixa de participar deste projeto, e as tarefas atribuídas a ela nele ficam sem responsável. Ela continua na organização e pode ser adicionada de novo.',
            confirmLabel: 'Remover do projeto',
            destructive: true,
          },
    );
    if (!confirmed) {
      return;
    }
    const removed = await attempt(
      button,
      () => removeParticipant(scope, projectId(), participant.identityId),
      (error) => page.reportFailure(error, PROJECT_MESSAGES),
    );
    if (!removed) {
      return;
    }
    if (losesProject) {
      // The project is no longer answered to this person: nothing of it may stay on screen.
      window.location.assign(projectsAddress(organization.id));
      return;
    }
    showToast({
      variant: 'success',
      title: self ? 'Você saiu do projeto' : 'Participante removido',
      message: self
        ? `Você não participa mais de ${projectName}.`
        : `${name} não participa mais de ${projectName}.`,
    });
    page.refresh();
  }

  /**
   * Draws one participant.
   *
   * @param {Participant} participant
   * @returns {HTMLElement}
   */
  function participantItem(participant) {
    const self = participant.identityId === session.identityId;
    const name = directory.nameOf(participant.identityId);
    const actions = [];
    if (editable() && isResourceId(participant.identityId)) {
      const remove = /** @type {HTMLButtonElement} */ (
        el('button', {
          className: 'btn btn-sm btn-outline-danger',
          text: self ? 'Sair do projeto' : 'Remover',
          // The visible word first, then who: several buttons with the same word are told
          // apart, and voice control still finds each by what is written on it.
          attrs: { type: 'button', 'aria-label': self ? null : `Remover ${name}` },
        })
      );
      remove.addEventListener('click', () => askRemoval(participant, remove));
      actions.push(remove);
    }
    return personEntry({
      name,
      knownName: directory.knownName(participant.identityId),
      self,
      details: metaLine([dated('Participa desde', participant.assignedAt)]),
      aside: [actions.length > 0 && el('div', { className: 'nx-people__actions' }, actions)],
    });
  }

  /** The identifiers of a page of a list, keeping only what has the form of one. */
  const identifiersOf = (result) =>
    (Array.isArray(result?.items) ? result.items : [])
      .map((item) => item?.identityId)
      .filter(isResourceId);

  const participants = pagedList({
    label: 'Participantes do projeto',
    loadingLabel: 'Carregando os participantes',
    className: 'nx-people',
    async loadPage({ cursor, limit, signal }) {
      const result = await listParticipants(scope, projectId(), { cursor, limit, signal });
      // The names are looked up before the page is drawn, so an entry is not drawn twice. A
      // failure of the names is kept by the directory; only what ends the page comes out of it.
      await directory.resolve(identifiersOf(result), signal);
      showNote();
      return result;
    },
    // A read may be what finds out that the project or the organization is no longer there for
    // this person: the page then replaces its parts with that state.
    onFailure: page.leavesPage,
    renderItem: participantItem,
    renderEmpty: () =>
      emptyState({
        iconNode: Users,
        title: 'Nenhum participante',
        description: editable()
          ? 'Adicione as pessoas da organização que vão trabalhar neste projeto.'
          : 'Este projeto não tem participantes.',
      }),
  });

  /**
   * Reads who already takes part in the project, for the dialog of an addition.
   *
   * @param {AbortSignal} signal cancels the reads when aborted
   * @returns {Promise<Set<string> | null>} the identifiers, or null when the project has more
   *   participants than the dialog reads
   */
  async function readParticipantIds(signal) {
    const ids = /** @type {Set<string>} */ (new Set());
    let cursor = /** @type {string | null} */ (null);
    for (let pages = 0; pages < MOST_PARTICIPANT_PAGES; pages += 1) {
      const result = /** @type {{ nextCursor?: unknown } | null} */ (
        await listParticipants(scope, projectId(), { cursor, limit: LARGEST_PAGE, signal })
      );
      for (const id of identifiersOf(result)) {
        ids.add(id);
      }
      cursor =
        typeof result?.nextCursor === 'string' && result.nextCursor ? result.nextCursor : null;
      if (cursor === null) {
        return ids;
      }
    }
    return null;
  }

  /** Opens the dialog in which people of the organization are added to the project. */
  function askAddition() {
    const { name: projectName } = project();
    /** Who already takes part; null while unknown, and when the project has too many to read. */
    let participating = /** @type {Set<string> | null} */ (null);
    let participantsRead = false;
    let changed = false;
    /** True from the moment the dialog starts to close: nothing said in it would be read. */
    let left = false;

    // Announced when it changes: the outcome of each addition, said where the person is. The
    // region is in the page from the start, empty and without size, because a region that only
    // appears together with its first text is not announced by every screen reader.
    const outcome = el('div', { attrs: { 'aria-live': 'polite' } });
    const say = (node) => render(outcome, node);

    /**
     * Tells the person why an addition did not happen: inside the dialog, or on the page when
     * the dialog was left while the request ran. The dialog can be left at any time, unlike the
     * ones that hold a form: what it may lose is only the place where the outcome is said.
     */
    function reportFailure(error) {
      if (left) {
        page.reportFailure(error, PROJECT_MESSAGES);
        return;
      }
      if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
        return;
      }
      if (page.leavesPage(error)) {
        dialog.close();
        return;
      }
      if (error instanceof ApiError && error.code === 'project.archived') {
        // Nothing more can be added: the dialog has no purpose left, and the page says why.
        dialog.close();
        page.reportFailure(error, PROJECT_MESSAGES);
        return;
      }
      const { title, message } = describeError(error, { messages: PROJECT_MESSAGES });
      say(
        el(
          'div',
          { className: 'alert alert-danger nx-alert mt-3 mb-0', attrs: { role: 'alert' } },
          [
            el('div', { className: 'nx-alert__content' }, [
              el('p', { className: 'alert-heading', text: title }),
              el('p', { text: message }),
            ]),
          ],
        ),
      );
      // Whatever was refused, the entry on screen may be what made the person ask for it.
      changed = true;
      candidates.refresh();
    }

    /**
     * Adds one person and brings the dialog up to date.
     *
     * @param {Collaborator} person the person, as the list answered it
     * @param {string} name the name the person is shown by
     * @param {HTMLButtonElement} button the control that was activated
     */
    async function add(person, name, button) {
      const added = await attempt(
        button,
        () => addParticipant(scope, projectId(), person.identityId),
        reportFailure,
      );
      if (!added) {
        return;
      }
      if (left) {
        // The dialog was left while the request ran: the page learns of the change directly.
        page.refresh();
        return;
      }
      changed = true;
      participating?.add(person.identityId);
      say(
        el('p', {
          className: 'nx-people__note mt-3 mb-0',
          text: `${name} agora participa de ${projectName}.`,
        }),
      );
      candidates.refresh();
    }

    /**
     * Draws one person of the organization.
     *
     * @param {Collaborator} person
     * @returns {HTMLElement}
     */
    function candidateItem(person) {
      const name = directory.nameOf(person.identityId);
      let aside;
      if (participating?.has(person.identityId)) {
        aside = el('span', { className: 'badge nx-badge', text: 'Já participa' });
      } else if (isResourceId(person.identityId)) {
        const button = /** @type {HTMLButtonElement} */ (
          el('button', {
            className: 'btn btn-sm btn-secondary',
            text: 'Adicionar',
            attrs: { type: 'button', 'aria-label': `Adicionar ${name}` },
          })
        );
        button.addEventListener('click', () => add(person, name, button));
        aside = button;
      }
      return personEntry({
        name,
        knownName: directory.knownName(person.identityId),
        self: person.identityId === session.identityId,
        aside: [aside],
      });
    }

    const candidates = pagedList({
      label: 'Pessoas da organização',
      loadingLabel: 'Carregando as pessoas da organização',
      className: 'nx-people',
      async loadPage({ cursor, limit, signal }) {
        if (!participantsRead) {
          participating = await readParticipantIds(signal);
          participantsRead = true;
        }
        const result = /** @type {{ items?: unknown } | null} */ (
          await listCollaborators(scope, { cursor, limit, signal })
        );
        // The page just read names its own people: the directory keeps them, with no request.
        directory.learn(result?.items);
        return result;
      },
      onFailure(error) {
        if (!page.leavesPage(error)) {
          return false;
        }
        dialog.close();
        return true;
      },
      renderItem: candidateItem,
      renderEmpty: () =>
        emptyState({ iconNode: Users, title: 'Nenhuma pessoa para mostrar', headingLevel: 3 }),
    });

    const done = /** @type {HTMLButtonElement} */ (
      el('button', { className: 'btn btn-primary', text: 'Concluir', attrs: { type: 'button' } })
    );
    const dialog = openDialog({
      title: `Adicionar participantes a ${projectName}`,
      content: [
        el('div', { className: 'nx-stack' }, [
          el('div', { className: 'nx-stack nx-stack--sm' }, [
            el('div', {}, [
              el('p', {
                className: 'text-secondary mb-0',
                text: 'Escolha entre as pessoas ativas da organização. Quem participa de um projeto passa a vê-lo e, se não tiver o papel de leitor, pode receber tarefas dele.',
              }),
              outcome,
            ]),
            candidates.element,
          ]),
          el('div', { className: 'nx-form-actions' }, [done]),
        ]),
      ],
      initialFocus: done,
    });
    done.addEventListener('click', () => dialog.close());
    dialog.element.addEventListener('hide.bs.modal', () => {
      left = true;
    });
    dialog.closed.then(() => {
      candidates.cancel();
      if (changed) {
        page.refresh();
      }
    });
    candidates.open();
  }

  return {
    element: el('div', {}, [note, participants.element]),
    addButton(className) {
      const button = /** @type {HTMLButtonElement} */ (
        el('button', { className, attrs: { type: 'button' } }, [
          icon(UserPlus),
          el('span', { text: 'Adicionar participantes' }),
        ])
      );
      button.addEventListener('click', askAddition);
      return button;
    },
    open: () => void participants.open(),
    refresh: () => void participants.refresh(),
    cancel: () => participants.cancel(),
  };
}
