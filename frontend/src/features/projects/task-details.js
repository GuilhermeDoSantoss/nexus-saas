/**
 * One task, whole: the dialog a click on its title opens.
 *
 * It reads the task when it opens, so what it shows is current and carries the tag of its
 * version, and offers what the person may do with it: every change of state the life cycle
 * allows, and the edition.
 *
 * - A change of state made here names the version shown here. When it is no longer the one in
 *   force the change is not made: the dialog shows the task as it is now, says what happened, and
 *   the person decides again (task-move.js).
 * - Cancelling asks first, in this same dialog: a second one over it would break the focus trap
 *   of both (dialog.js).
 * - While a change is in flight the dialog cannot be left, because its answer is shown here and
 *   nowhere else. Reading holds nothing: the dialog can be closed while the task loads.
 * - The edition opens in the place of this dialog, on the version it showed.
 * - The page is read again once this dialog closed, never under it: after a change, after a
 *   refusal, and when the task turned out to be newer here than on the page.
 */
import { CircleAlert, Info, Pencil } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { attempt } from '../../shared/components/change-dialog.js';
import { openDialog } from '../../shared/components/dialog.js';
import { errorState } from '../../shared/components/error-state.js';
import { icon } from '../../shared/components/icon.js';
import { showToast } from '../../shared/components/toast.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { calendarDayElement, dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { cancellationQuestion, describeSuperseded, moveTask } from './task-move.js';
import { TASK_MESSAGES, isOverdue, movesFrom, overdueBadge, taskStatusBadge } from './task-view.js';
import { readTask } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./task-view.js').TaskMove} TaskMove */

/** One fact of the task: what it is, and its value. */
const fact = (term, value) =>
  el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el('dd', { className: 'nx-detail-list__value nx-task-details__value' }, [value].flat()),
  ]);

/** A line that tells what became of a request, announced when it appears. */
const outcome = ({ variant, title, message, supportCode = null }) =>
  el(
    'div',
    {
      className: `alert alert-${variant} nx-alert mb-0`,
      attrs: { role: variant === 'danger' ? 'alert' : 'status' },
    },
    [
      icon(variant === 'danger' ? CircleAlert : Info, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('p', { className: 'alert-heading', text: title }),
        el('p', { text: message }),
        supportCode &&
          el('p', { className: 'small' }, [
            'Código de suporte: ',
            el('span', { className: 'nx-code', text: supportCode }),
          ]),
      ]),
    ],
  );

/**
 * Opens the dialog of a task.
 *
 * @param {object} context
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   organization on screen
 * @param {string} context.projectId identifier of the project
 * @param {Pick<Task, 'id' | 'title' | 'updatedAt'>} context.task the task, as the page listed it
 * @param {string} context.ownId identifier of the signed-in person
 * @param {import('./people-directory.js').PeopleDirectory} context.directory the names of the
 *   people
 * @param {(task: Task) => boolean} context.mayMove whether the person is offered a change of
 *   state of a task
 * @param {() => boolean} context.mayEdit whether the person is offered the edition
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the dialog asks of the page
 * @param {(shown: { value: Task, etag: string }, stale: boolean) => void} context.onEdit called
 *   once this dialog is gone, to edit the version it showed; `stale` tells that the page behind
 *   is older than what was shown
 * @param {(error: unknown) => void} context.onRefused called with what a change of state was
 *   refused for, which may be news about the project or about the person's role
 * @param {() => void} context.onChanged called once this dialog is gone when the tasks on the
 *   page are no longer as they were read
 * @returns {void}
 */
export function openTaskDetails({
  scope,
  projectId,
  task: listed,
  ownId,
  directory,
  mayMove,
  mayEdit,
  page,
  onEdit,
  onRefused,
  onChanged,
}) {
  /** The version on screen; null until the task is read. */
  let shown = /** @type {{ value: Task, etag: string } | null} */ (null);
  /** Whether the tasks behind the dialog are known to be old. */
  let stale = false;
  /** Whether the dialog was left for the edition, which then takes care of the page. */
  let editing = false;
  const latest = createLatestOnly();

  const dialog = openDialog({ title: listed.title, content: [loading()] });

  /**
   * Holds the dialog while a change is in flight, and releases it: nothing else can be asked for
   * meanwhile, and the answer has where to be shown.
   */
  function hold(held) {
    dialog.setDismissible(!held);
    for (const button of dialog.element.querySelectorAll('.modal-body button')) {
      /** @type {HTMLButtonElement} */ (button).disabled = held;
    }
  }

  /** What is shown while the task is read. */
  function loading() {
    return el('div', { className: 'placeholder-glow', attrs: { role: 'status' } }, [
      el('span', { className: 'visually-hidden', text: 'Carregando a tarefa' }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
    ]);
  }

  /** Who a person is, for a fact of the task. */
  const person = (identityId) =>
    `${directory.nameOf(identityId)}${identityId === ownId ? ' (você)' : ''}`;

  /**
   * The facts of the task.
   *
   * @param {Task} task
   */
  const facts = (task) =>
    el('dl', { className: 'nx-detail-list nx-task-details__facts' }, [
      fact('Situação', [taskStatusBadge(task.status), isOverdue(task) && overdueBadge()]),
      fact('Responsável', task.assigneeId === null ? 'Sem responsável' : person(task.assigneeId)),
      fact('Prazo', calendarDayElement(task.dueDate) ?? 'Sem prazo'),
      fact('Criada em', [dateElement(task.createdAt), ` por ${person(task.createdBy)}`]),
      task.updatedAt !== task.createdAt &&
        fact('Atualizada em', dateElement(task.updatedAt, { withTime: true })),
    ]);

  /**
   * Shows the version last read, and what became of the last request when there is something to
   * say about it.
   *
   * @param {{ variant: 'info' | 'danger', title: string, message: string, supportCode?: string | null } | null} [news]
   */
  function draw(news = null) {
    const { value: task } = /** @type {{ value: Task }} */ (shown);
    const moves = mayMove(task) ? movesFrom(task.status) : [];
    const buttons = moves.map((move, index) => moveButton(move, index === 0));
    dialog.replace({
      title: task.title,
      content: [
        el('div', { className: 'nx-stack' }, [
          news && outcome(news),
          facts(task),
          // Not a region: the page behind has one called "Descrição", which is the project's.
          el('div', {}, [
            el('h3', { className: 'nx-task-details__title', text: 'Descrição' }),
            // Data typed by a person: written as text, with the line breaks it was typed with.
            task.description
              ? el('p', { className: 'nx-project__description-text', text: task.description })
              : el('p', {
                  className: 'text-secondary mb-0',
                  text: 'Esta tarefa não tem descrição.',
                }),
          ]),
          // The changes of state apart from the edition: the first ones are made on the spot.
          buttons.length > 0 &&
            el('div', { attrs: { role: 'group', 'aria-labelledby': 'task-moves-title' } }, [
              el('h3', {
                className: 'nx-task-details__title',
                text: 'Mudar a situação',
                attrs: { id: 'task-moves-title' },
              }),
              el('div', { className: 'nx-form-actions' }, buttons),
            ]),
          mayEdit() && el('div', { className: 'nx-task-details__edit' }, [editButton()]),
        ]),
      ],
      // On the dialog and not on its first button, which changes the task: a second Enter on the
      // title that opened it would otherwise start or finish the task.
      initialFocus: dialog.element,
    });
  }

  /** Reads the task and shows it; a failure is shown in its place, with a way to try again. */
  async function read() {
    dialog.replace({
      title: listed.title,
      content: [loading()],
      // "Tentar novamente" is gone with the error it was part of: the focus rests on the dialog.
      initialFocus: dialog.element,
    });
    try {
      shown = await latest.run(async (signal) => {
        const answer = await readTask(scope, projectId, listed.id, { signal });
        // Whoever created it may be nobody the page has named yet.
        await directory.resolve(
          [answer.value.assigneeId, answer.value.createdBy].filter((id) => id !== null),
          signal,
        );
        return answer;
      });
      // Somebody changed the task since the page listed it.
      stale ||= shown.value.updatedAt !== listed.updatedAt;
      draw();
    } catch (error) {
      if (isCancellation(error)) {
        return;
      }
      if (page.leavesPage(error)) {
        dialog.close();
        return;
      }
      dialog.replace({
        title: listed.title,
        content: [
          errorState(error, {
            headingLevel: 3,
            messages: TASK_MESSAGES,
            onRetry: () => void read(),
          }),
        ],
      });
    }
  }

  /** The button of a change of state. */
  function moveButton(move, usual) {
    const destructive = move.to === 'CANCELED';
    const className = usual ? 'btn-primary' : destructive ? 'btn-outline-danger' : 'btn-secondary';
    const button = /** @type {HTMLButtonElement} */ (
      el('button', { className: `btn ${className}`, text: move.label, attrs: { type: 'button' } })
    );
    button.addEventListener('click', () => (destructive ? ask(move) : void send(move, button)));
    return button;
  }

  /** The button that leaves this dialog for the edition. */
  function editButton() {
    const button = el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(Pencil),
      el('span', { text: 'Editar tarefa' }),
    ]);
    button.addEventListener('click', () => {
      editing = true;
      dialog.close();
    });
    return button;
  }

  /**
   * Asks before the change of state there is no way back from.
   *
   * @param {TaskMove} move
   */
  function ask(move) {
    const { value: task } = /** @type {{ value: Task }} */ (shown);
    const { title, message, confirmLabel, cancelLabel } = cancellationQuestion(task);
    const confirm = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-danger',
        text: confirmLabel,
        attrs: { type: 'button' },
      })
    );
    const back = el('button', {
      className: 'btn btn-secondary',
      text: cancelLabel,
      attrs: { type: 'button' },
    });
    confirm.addEventListener('click', () => void send(move, confirm));
    back.addEventListener('click', () => draw());
    dialog.replace({
      title,
      content: [
        el('div', { className: 'nx-stack' }, [
          el('p', { className: 'mb-0', text: message }),
          el('div', { className: 'nx-form-actions' }, [back, confirm]),
        ]),
      ],
      // The safe choice, as in every confirmation.
      initialFocus: back,
    });
  }

  /**
   * Makes a change of state on the version shown.
   *
   * @param {TaskMove} move
   * @param {HTMLButtonElement} button the control that was activated
   */
  async function send(move, button) {
    const { value: task, etag } = /** @type {{ value: Task, etag: string }} */ (shown);
    /** @type {import('./task-move.js').MoveOutcome | undefined} */
    let answer;
    hold(true);
    // The button that was activated is the one that shows the wait (busy-button.js).
    button.disabled = false;
    const sent = await attempt(
      button,
      async () => {
        answer = await moveTask(scope, projectId, { task, etag, to: move.to });
      },
      report,
    );
    if (!sent || !answer) {
      return;
    }
    stale = true;
    if (answer.moved) {
      showToast({ variant: 'success', title: move.done, message: task.title });
      dialog.close();
      return;
    }
    shown = { value: answer.value, etag: answer.etag };
    draw(describeSuperseded(task, answer.value, move.to));
  }

  /**
   * Tells the person why a change of state was not made.
   *
   * @param {unknown} error what the request threw
   */
  function report(error) {
    hold(false);
    if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
      return;
    }
    if (page.leavesPage(error)) {
      dialog.close();
      return;
    }
    if (error instanceof ApiError && error.code === 'project.archived') {
      // Nothing more can be done with the task: the page says why, and shows it. Telling it reads
      // the whole page again, so the closing asks for nothing more.
      stale = false;
      dialog.close();
      void dialog.closed.then(() => page.reportFailure(error, TASK_MESSAGES));
      return;
    }
    onRefused(error);
    // Whatever was refused, what is on the page may be what made the person ask for it.
    stale = true;
    draw({ variant: 'danger', ...describeError(error, { messages: TASK_MESSAGES }) });
  }

  dialog.closed.then(() => {
    latest.cancel();
    if (editing && shown) {
      onEdit(shown, stale);
    } else if (stale) {
      onChanged();
    }
  });
  void read();
}
