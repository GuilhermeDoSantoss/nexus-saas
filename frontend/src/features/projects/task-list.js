/**
 * The list: the tasks of a project one under the other, newest first, with the state written on
 * each.
 *
 * It is not a lesser board. Everything the board does is done here with the same buttons and the
 * same dialog, and it is what opens by default where the columns do not fit (task-filters.js).
 */
import { ListChecks, SearchX } from 'lucide';
import { emptyState } from '../../shared/components/empty-state.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { el } from '../../shared/utils/dom.js';
import { taskEntry } from './task-card.js';

/** @typedef {import('./tasks-api.js').Task} Task */

/**
 * Creates the list.
 *
 * @param {object} options
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) => Promise<unknown>} options.loadPage
 *   reads one page of the tasks, with the filters in use
 * @param {import('./task-card.js').TaskActions} options.actions what an entry asks of the screen
 * @param {(error: unknown) => boolean} options.onFailure asked first about a read that failed
 *   (paged-list.js)
 * @param {boolean} options.filtered whether a filter is in use: an empty list then says so
 * @param {() => string} options.emptyText what to say of a project with no task at all; asked
 *   when it is shown, because who may create one depends on the project being active
 * @param {() => void} options.onClearFilters shows every task again
 * @returns {{
 *   element: HTMLElement,
 *   open: () => void,
 *   refresh: () => Promise<void>,
 *   cancel: () => void,
 * }} `refresh` settles when the list is drawn
 */
export function createTaskList({
  loadPage,
  actions,
  onFailure,
  filtered,
  emptyText,
  onClearFilters,
}) {
  /** What an empty list shows when the filters may be the reason. */
  function nothingMatches() {
    const clear = el('button', {
      className: 'btn btn-secondary',
      text: 'Limpar filtros',
      attrs: { type: 'button' },
    });
    clear.addEventListener('click', onClearFilters);
    return emptyState({
      iconNode: SearchX,
      title: 'Nenhuma tarefa com estes filtros',
      description: 'Escolha outra situação ou outro responsável, ou veja todas as tarefas.',
      actions: [clear],
    });
  }

  const tasks = pagedList({
    label: 'Tarefas do projeto',
    loadingLabel: 'Carregando as tarefas',
    className: 'nx-task-list',
    loadPage,
    onFailure,
    renderItem: (/** @type {Task} */ task) => taskEntry(task, actions, { inList: true }).element,
    renderEmpty: () =>
      filtered
        ? nothingMatches()
        : emptyState({
            iconNode: ListChecks,
            title: 'Nenhuma tarefa neste projeto',
            description: emptyText(),
          }),
  });
  return {
    element: el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [tasks.element]),
    ]),
    open: () => void tasks.open(),
    refresh: () => tasks.refresh(),
    cancel: () => tasks.cancel(),
  };
}
