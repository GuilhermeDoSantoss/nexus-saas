/**
 * The tasks of the project on screen: the two ways to see them, the filters, and what each role
 * does with them.
 *
 * Part of the project page (project-page.js), which explains the rules the page follows. What is
 * specific to this part:
 *
 *   everyone who sees the project   sees every task of it, as a board (task-board.js) or as a
 *                                   list (task-list.js), and opens each (task-details.js)
 *   proprietário, administrador,    create, edit and assign tasks (task-form.js) and change the
 *   gestor                          state of any (task-move.js)
 *   membro                          changes the state of the tasks assigned to them
 *   leitor                          changes nothing
 *
 * - What is offered is a courtesy (permissions.js); the backend judges each request.
 * - A change to a task changes nothing else on the page, so only the tasks are read again; after a
 *   change of state asked for on a card, only the columns involved. A refusal may be news about
 *   the project itself (archived) or about the person's role, and then the whole page is read
 *   again.
 * - The section stays out of the live region of the page, as the lists do (paged-list.js): a
 *   change of state would have the numbers of two columns read aloud next to the notice that
 *   already says what happened.
 * - Nothing is ever sent again by the page. A task that changed before a request reached it is
 *   shown as it is now, and the person decides.
 * - An archived project is read-only: its tasks are shown and nothing is offered.
 */
import { Plus } from 'lucide';
import { NAMES_UNAVAILABLE } from '../../shared/api/people-directory.js';
import { holdUntilRedrawn } from '../../shared/components/busy-button.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { canChangeTaskStatus, canManageTasks } from '../../shared/utils/permissions.js';
import { readParticipantIds } from './project-people.js';
import { createTaskBoard } from './task-board.js';
import { openTaskDetails } from './task-details.js';
import {
  MINE,
  assigneeFilter,
  keepTaskSelection,
  statusFilter,
  taskSelectionInAddress,
  viewSwitch,
} from './task-filters.js';
import { askTaskCreation, openTaskEdition } from './task-form.js';
import { createTaskList } from './task-list.js';
import { confirmMove, describeSuperseded, moveTask } from './task-move.js';
import { TASK_MESSAGES, movesFrom } from './task-view.js';
import { listTasks } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */
/** @typedef {import('./projects-api.js').Project} Project */

/** What a role that does not manage the tasks is told about what it can do with them. */
const ROLE_NOTES = {
  MEMBER:
    'Com o papel de membro, você muda a situação das tarefas atribuídas a você. As demais alterações ficam com quem administra o projeto.',
  // The list of participants, on the same page, says why this role is not answered the names.
  VIEWER:
    'Com o papel de leitor, você acompanha as tarefas sem alterá-las, e cada responsável aparece pelo final do identificador.',
};

/**
 * Creates the tasks section of the page.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the section asks of the page
 * @param {import('../../shared/api/people-directory.js').PeopleDirectory} context.directory the names of the
 *   people of the organization
 * @param {() => Project} context.project the project as the page last read it; asked every time,
 *   because the page reads it again after each change
 * @returns {{
 *   element: HTMLElement,
 *   create: HTMLButtonElement | null,
 *   showProject: () => void,
 *   open: () => void,
 *   refresh: () => void,
 *   cancel: () => void,
 * }} `create` is the button that starts a creation, in the section already, for the page to hide
 *   with its other controls; `showProject` brings what the section says up to the status of the
 *   project; `open` reads the tasks, `refresh` reads them again, `cancel` drops what is in flight
 */
export function createTaskSection({ session, organization, scope, page, directory, project }) {
  const { role } = organization;
  const { identityId: ownId } = session;
  const manages = canManageTasks(role);
  const projectId = project().id;
  const active = () => project().status === 'ACTIVE';
  const mayMove = (task) => active() && canChangeTaskStatus(role, task.assigneeId === ownId);
  const people = createLatestOnly();
  let selection = taskSelectionInAddress();

  /** Whose tasks the API is asked for; null for everybody's. */
  const assigneeId = () => (selection.assignee === MINE ? ownId : selection.assignee);

  // Lines above the tasks: what the role can do, and why entries have no name.
  const roleNote = el('p', { className: 'nx-people__note', text: ROLE_NOTES[role] });
  const namesNote = el('p', {
    className: 'nx-people__note',
    text: NAMES_UNAVAILABLE,
    attrs: { hidden: true },
  });

  /**
   * The reads whose tasks on screen have an assignee without a name, each by the state it asked
   * for (null for every state). Kept apart because the columns of the board are read apart: one
   * whose tasks have no assignee knows nothing about the names missing in another.
   *
   * @type {Set<TaskStatus | null>}
   */
  const unnamed = new Set();

  /** Reads one page of tasks, with the names of who does them. */
  async function loadPage({ status, cursor, limit, signal }) {
    const result = /** @type {{ items?: unknown } | null} */ (
      await listTasks(scope, projectId, {
        status,
        assigneeId: assigneeId(),
        cursor,
        limit,
        signal,
      })
    );
    const assignees = (Array.isArray(result?.items) ? result.items : [])
      .map((task) => task?.assigneeId)
      .filter((id) => typeof id === 'string');
    const missing = (await directory.resolve(assignees, signal)) === 'unavailable';
    // A read that was dropped meanwhile says nothing about what is on screen.
    if (!signal.aborted) {
      if (missing) {
        unnamed.add(status);
      } else {
        unnamed.delete(status);
      }
      namesNote.hidden = unnamed.size === 0;
    }
    return result;
  }

  /**
   * Reads again the tasks a change touched.
   *
   * @param {TaskStatus[]} [statuses] the states involved; every one when not given
   * @returns {Promise<void>} settles when they are drawn
   */
  async function refreshTasks(statuses) {
    // A change may settle after the page showed that it has nothing left to show.
    if (!page.hasLeft()) {
      await view.refresh(statuses);
    }
  }

  /**
   * What a dialog asks of the page: after a change only the tasks are read again; after a refusal
   * the whole page is, because the reason may be in the project or in the person's role.
   */
  function dialogContext() {
    let refused = false;
    return {
      scope,
      projectId,
      ownId,
      directory,
      page: {
        refresh: () => (refused ? page.refresh() : void refreshTasks()),
        leavesPage: page.leavesPage,
      },
      onRefused() {
        refused = true;
      },
    };
  }

  /**
   * Makes a change of state asked for on a card, by its button or by a drop.
   *
   * @param {Task} task the task as the card shows it
   * @param {TaskStatus} to the state asked for
   * @param {HTMLButtonElement} button the button of the card, which shows it is working
   */
  async function move(task, to, button) {
    // A card that is being changed, or was and is about to be redrawn, takes no other request: it
    // would be about a state the task has already left. A drop does not go through the button, so
    // the button being busy does not stop it.
    if (button.getAttribute('aria-busy') === 'true' || !(await confirmMove(task, to))) {
      return;
    }
    /** @type {import('./task-move.js').MoveOutcome | undefined} */
    let answer;
    await attempt(
      button,
      async () => {
        answer = await moveTask(scope, projectId, { task, to });
      },
      (error) => page.reportFailure(error, TASK_MESSAGES),
    );
    if (!answer) {
      return;
    }
    if (answer.moved) {
      const made = movesFrom(task.status).find((offered) => offered.to === to);
      showToast({
        variant: 'success',
        title: made?.done ?? 'Tarefa atualizada',
        // The title it has now: somebody may have renamed it since the card was drawn.
        message: answer.value.title,
      });
    } else {
      showToast(describeSuperseded(task, answer.value, to));
    }
    await holdUntilRedrawn(button, refreshTasks([task.status, answer.value.status]));
  }

  /** Opens the dialog of a task, and the edition when that is what the person goes on to. */
  function open(task) {
    // One context for both: a refusal met in the first is still news when the second closes.
    const context = dialogContext();
    openTaskDetails({
      scope,
      projectId,
      task,
      ownId,
      directory,
      mayMove,
      mayEdit: () => manages && active(),
      page,
      onEdit: (shown, pageIsStale) =>
        openTaskEdition(context, shown, {
          pageIsStale,
          onSaved: () => showToast({ variant: 'success', title: 'Tarefa atualizada' }),
        }),
      onRefused: context.onRefused,
      onChanged: context.page.refresh,
    });
  }

  const actions = { ownId, directory, mayMove, open, move };

  /** Whether a task is among the ones the filters in use let through. */
  const isShown = (task) =>
    (selection.assignee === null || task.assigneeId === assigneeId()) &&
    (selection.view === 'board' || selection.status === null || task.status === selection.status);

  /** Opens the form that creates a task. */
  function askCreation() {
    askTaskCreation(dialogContext(), (created) =>
      showToast({
        variant: 'success',
        title: 'Tarefa criada',
        message: isShown(created)
          ? created.title
          : `${created.title}. Ela não aparece com os filtros em uso.`,
      }),
    );
  }

  /** Shows every task again, from the empty state of a filtered list. */
  function clearFilters() {
    assignees.clear();
    select({ status: null, assignee: null }, { cleared: true });
    // The button that was used is gone with the empty state: the focus goes to the filters the
    // person has just cleared, not to the top of the document.
    assignees.element.querySelector('select')?.focus();
  }

  /** What is on screen for the current selection: the board or the list, not yet read. */
  function createView() {
    if (selection.view === 'board') {
      return createTaskBoard({ loadPage, actions, onFailure: page.leavesPage });
    }
    const { status } = selection;
    return createTaskList({
      loadPage: (request) => loadPage({ status, ...request }),
      actions,
      onFailure: page.leavesPage,
      filtered: status !== null || selection.assignee !== null,
      emptyText: () =>
        manages && active()
          ? 'Crie a primeira tarefa e escolha quem vai cuidar dela.'
          : 'Quando houver tarefas, elas aparecem aqui.',
      onClearFilters: clearFilters,
    });
  }

  let view = createView();
  const holder = el('div', {}, [view.element]);

  const assignees = assigneeFilter({
    selected: selection.assignee,
    ownId,
    nameOf: directory.nameOf,
    onChange: (assignee) => select({ assignee }),
  });
  const filters = el('div', { className: 'nx-filters' });
  /** The filter by state belongs to the list: the board has a column for each. */
  const drawFilters = () =>
    render(
      filters,
      assignees.element,
      selection.view === 'list' && statusFilter(selection.status, (status) => select({ status })),
    );
  drawFilters();

  /**
   * Changes what is being looked at: keeps it in the address and reads the tasks for it.
   *
   * @param {Partial<import('./task-filters.js').TaskSelection>} change
   * @param {object} [options]
   * @param {boolean} [options.cleared] whether the change did not come from the filters, which
   *   then still show what was chosen before
   */
  function select(change, { cleared = false } = {}) {
    selection = { ...selection, ...change };
    keepTaskSelection(selection);
    // A filter the person is using is never redrawn: it has the focus.
    if ('view' in change || cleared) {
      drawFilters();
    }
    unnamed.clear();
    // A new view for the new selection: the one on screen is dropped with what it had in flight.
    view.cancel();
    view = createView();
    render(holder, view.element);
    view.open();
  }

  /**
   * Offers in the filter everybody who takes part in the project.
   *
   * A courtesy next to a list that is already correct: when the participants cannot be read, the
   * filter keeps the choices it has and nothing is said.
   */
  async function readPeople() {
    try {
      const ids = await people.run(async (signal) => {
        const { ids: participants } = await readParticipantIds(scope, projectId, signal);
        await directory.resolve(Array.from(participants), signal);
        return participants;
      });
      assignees.offer(ids);
    } catch (error) {
      if (!isCancellation(error)) {
        page.leavesPage(error);
      }
    }
  }

  let create = /** @type {HTMLButtonElement | null} */ (null);
  if (manages) {
    create = /** @type {HTMLButtonElement} */ (
      el('button', { className: 'btn btn-primary', attrs: { type: 'button' } }, [
        icon(Plus),
        el('span', { text: 'Nova tarefa' }),
      ])
    );
    create.addEventListener('click', askCreation);
  }

  const element = el(
    'section',
    {
      className: 'nx-stack nx-stack--sm',
      attrs: { 'aria-labelledby': 'tasks-title', 'aria-live': 'off' },
    },
    [
      el('div', { className: 'nx-section-header' }, [
        el('h2', { className: 'card-title mb-0', text: 'Tarefas', attrs: { id: 'tasks-title' } }),
        create,
      ]),
      el('div', { className: 'nx-section-header' }, [
        filters,
        viewSwitch(selection.view, (chosen) => select({ view: chosen })),
      ]),
      el('div', {}, [roleNote, namesNote]),
      holder,
    ],
  );

  /** What the role can do is said only while something can be done. */
  const showProject = () => {
    roleNote.hidden = !ROLE_NOTES[role] || !active();
  };
  showProject();

  return {
    element,
    create,
    showProject,
    open() {
      view.open();
      void readPeople();
    },
    refresh() {
      void view.refresh();
      void readPeople();
    },
    cancel() {
      view.cancel();
      people.cancel();
    },
  };
}
