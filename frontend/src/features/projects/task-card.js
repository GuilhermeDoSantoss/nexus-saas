/**
 * One task, as the board and the list show it: the title, who does it, when it is due, and the
 * usual next step in one click.
 *
 * - The title is a button: it opens the task (task-details.js), where everything about it is and
 *   every change of state is offered. A card offers only the usual next step, so that finishing a
 *   task is one click and a column of cards is not a wall of buttons.
 * - That button says what it does and to which task ("Concluir", named "Concluir Revisar o
 *   contrato"): a screen reader lists several of them, and voice control finds each by the words
 *   on it.
 * - The state is written on an entry of the list. On the board the column says it, and the word
 *   "Prazo" is left to the calendar next to the date: a card has little width. A screen reader is
 *   told the word in both.
 * - Titles and names are data typed by people, written as text.
 */
import { CalendarDays, UserRound } from 'lucide';
import { avatar } from '../../shared/components/avatar.js';
import { icon } from '../../shared/components/icon.js';
import { calendarDayElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { isOverdue, movesFrom, overdueBadge, taskStatusBadge } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * What a card asks of the screen it is on.
 *
 * @typedef {object} TaskActions
 * @property {string} ownId identifier of the signed-in person
 * @property {import('../../shared/api/people-directory.js').PeopleDirectory} directory the names of the people
 * @property {(task: Task) => boolean} mayMove whether the person is offered a change of state of
 *   this task (permissions.js)
 * @property {(task: Task) => void} open shows the whole task
 * @property {(task: Task, to: TaskStatus, button: HTMLButtonElement) => void} move asks for a
 *   change of state; `button` shows it is working
 */

/**
 * Who does the task: the avatar and the name, or that nobody does.
 *
 * @param {Task} task
 * @param {TaskActions} actions
 * @returns {HTMLElement}
 */
function assigneeLine({ assigneeId }, { ownId, directory }) {
  if (assigneeId === null) {
    return el('p', { className: 'nx-task__fact' }, [
      icon(UserRound),
      el('span', { text: 'Sem responsável' }),
    ]);
  }
  const name = directory.nameOf(assigneeId);
  return el('p', { className: 'nx-task__fact' }, [
    avatar({ name: directory.knownName(assigneeId), size: 'sm' }),
    el('span', {}, [
      el('span', { className: 'visually-hidden', text: 'Responsável: ' }),
      assigneeId === ownId ? `${name} (você)` : name,
    ]),
  ]);
}

/**
 * When the task is due, marked when the day has passed and the work is not over; null for a task
 * without a due date.
 *
 * @param {Task} task
 * @param {boolean} inList whether there is room to write what the date is
 * @returns {HTMLElement | null}
 */
function dueLine(task, inList) {
  const day = calendarDayElement(task.dueDate);
  return (
    day &&
    el('p', { className: 'nx-task__fact' }, [
      icon(CalendarDays),
      el('span', { className: 'nx-task__due' }, [
        el('span', {}, [
          el('span', { className: inList ? '' : 'visually-hidden', text: 'Prazo: ' }),
          day,
        ]),
        isOverdue(task) && overdueBadge(),
      ]),
    ])
  );
}

/**
 * Draws one task.
 *
 * @param {Task} task the task, as the list answered it
 * @param {TaskActions} actions
 * @param {object} [options]
 * @param {boolean} [options.inList] whether the entry is a row of the list, with its state written
 *   on it, and not a card of the board; defaults to false
 * @returns {{ element: HTMLElement, move: HTMLButtonElement | null }} the entry, an `<li>`, and
 *   the button of the usual next step, null when the person is offered none
 */
export function taskEntry(task, actions, { inList = false } = {}) {
  const title = el('button', {
    className: 'nx-task__title',
    text: task.title,
    attrs: { type: 'button' },
  });
  title.addEventListener('click', () => actions.open(task));

  const [next] = actions.mayMove(task) ? movesFrom(task.status) : [];
  let move = /** @type {HTMLButtonElement | null} */ (null);
  if (next) {
    const button = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-sm btn-secondary',
        text: next.label,
        attrs: { type: 'button', 'aria-label': `${next.label} ${task.title}` },
      })
    );
    button.addEventListener('click', () => actions.move(task, next.to, button));
    move = button;
  }

  const element = el('li', { className: 'nx-task' }, [
    el('div', { className: 'nx-task__body' }, [
      title,
      el('div', { className: 'nx-task__facts' }, [
        dueLine(task, inList),
        assigneeLine(task, actions),
      ]),
    ]),
    (inList || move) &&
      el('div', { className: 'nx-task__aside' }, [inList && taskStatusBadge(task.status), move]),
  ]);
  return { element, move };
}
