/**
 * The board: the tasks of a project in one column for each state.
 *
 * Every column is a list of its own, read with the filter by state of the API and paged
 * separately. The alternative, reading every task and splitting them here, would show the first
 * page of the project as if it were the whole of it: a project with many finished tasks would
 * have an empty "A fazer".
 *
 * - The number beside the name of a column is how many tasks its first page has, followed by "+"
 *   when there are more. The API gives no total, so none is shown. A column that could not be
 *   read shows no number.
 * - After a change of state only the columns involved are read again.
 * - Where the columns do not fit side by side the board scrolls sideways inside itself, and the
 *   page does not. It can be scrolled with the keyboard, which is why the board takes the focus.
 * - Cards may also be dragged (task-drag.js).
 */
import { pagedList } from '../../shared/components/paged-list.js';
import { el, render } from '../../shared/utils/dom.js';
import { taskEntry } from './task-card.js';
import { createTaskDrag } from './task-drag.js';
import { TASK_STATUS_CODES, taskStatusPlural } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * Tasks per page of a column. Five columns share the height of the page, so each shows less than
 * a list does.
 */
const COLUMN_PAGE_SIZE = 10;

/** What each column says when nothing is in it. */
const EMPTY = {
  TODO: 'Nada a fazer por aqui.',
  IN_PROGRESS: 'Nenhuma tarefa em andamento.',
  BLOCKED: 'Nenhuma tarefa bloqueada.',
  DONE: 'Nenhuma tarefa concluída.',
  CANCELED: 'Nenhuma tarefa cancelada.',
};

/**
 * Writes how many tasks a column has.
 *
 * @param {HTMLElement} target where it is written
 * @param {number} shown how many are in the first page
 * @param {boolean} more whether there are others after them
 */
function writeCount(target, shown, more) {
  const words = shown === 1 ? '1 tarefa' : `${shown} tarefas`;
  render(
    target,
    el('span', { text: more ? `${shown}+` : String(shown), attrs: { 'aria-hidden': 'true' } }),
    el('span', { className: 'visually-hidden', text: more ? `mais de ${words}` : words }),
  );
}

/**
 * Creates the board.
 *
 * @param {object} options
 * @param {(page: { status: TaskStatus, cursor: string | null, limit: number, signal: AbortSignal }) => Promise<unknown>} options.loadPage
 *   reads one page of the tasks in a state, with the other filters in use
 * @param {import('./task-card.js').TaskActions} options.actions what a card asks of the screen
 * @param {(error: unknown) => boolean} options.onFailure asked first about a read that failed
 *   (paged-list.js)
 * @returns {{
 *   element: HTMLElement,
 *   open: () => void,
 *   refresh: (statuses?: TaskStatus[]) => Promise<void>,
 *   cancel: () => void,
 * }} `refresh` reads the columns of these states again, or all of them, and settles when they are
 *   drawn
 */
export function createTaskBoard({ loadPage, actions, onFailure }) {
  const drag = createTaskDrag({ onDrop: actions.move });

  const columns = TASK_STATUS_CODES.map((status) => {
    const titleId = `tasks-column-${status.toLowerCase().replace('_', '-')}`;
    const name = taskStatusPlural(status);
    const count = el('span', { className: 'nx-board__count' });
    const tasks = pagedList({
      label: `Tarefas: ${name}`,
      loadingLabel: `Carregando as tarefas: ${name}`,
      className: 'nx-board__tasks',
      limit: COLUMN_PAGE_SIZE,
      async loadPage({ cursor, limit, signal }) {
        const page = /** @type {{ items?: unknown, nextCursor?: unknown } | null} */ (
          await loadPage({ status, cursor, limit, signal })
        );
        if (cursor === null && Array.isArray(page?.items) && !signal.aborted) {
          writeCount(count, page.items.length, Boolean(page.nextCursor));
        }
        return page;
      },
      onFailure(error) {
        // The number of before would stand next to an error, as if it were current.
        count.replaceChildren();
        return onFailure(error);
      },
      renderItem(/** @type {Task} */ task) {
        const { element, move } = taskEntry(task, actions);
        if (move) {
          drag.card(element, task, move);
        }
        return element;
      },
      renderEmpty: () => el('p', { className: 'nx-board__empty', text: EMPTY[status] }),
    });
    const element = el(
      'section',
      { className: 'nx-board__column', attrs: { 'aria-labelledby': titleId } },
      [
        el('h3', { className: 'nx-board__title', attrs: { id: titleId } }, [
          el('span', { text: name }),
          count,
        ]),
        tasks.element,
      ],
    );
    drag.column(element, status);
    return { status, tasks, element };
  });

  return {
    element: el(
      'div',
      {
        className: 'nx-board',
        attrs: { role: 'region', 'aria-label': 'Quadro de tarefas', tabindex: '0' },
      },
      columns.map(({ element }) => element),
    ),
    open: () => columns.forEach(({ tasks }) => void tasks.open()),
    async refresh(statuses = TASK_STATUS_CODES) {
      await Promise.all(
        columns
          .filter(({ status }) => statuses.includes(status))
          .map(async ({ tasks }) => {
            await tasks.refresh();
            drag.settle();
          }),
      );
    },
    cancel: () => columns.forEach(({ tasks }) => tasks.cancel()),
  };
}
