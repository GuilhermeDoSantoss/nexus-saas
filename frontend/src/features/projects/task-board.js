/**
 * O quadro: as tarefas de um projeto em uma coluna para cada situação.
 *
 * Cada coluna é uma lista própria, lida com o filtro por situação da API e paginada em separado. A
 * alternativa, ler todas as tarefas e dividi-las aqui, mostraria a primeira página do projeto como
 * se fosse ele inteiro: um projeto com muitas tarefas concluídas teria um "A fazer" vazio.
 *
 * - O número ao lado do nome de uma coluna é quantas tarefas a primeira página dela tem, seguido de
 *   "+" quando há mais. A API não dá total, então nenhum é mostrado. Uma coluna que não pôde ser
 *   lida não mostra número.
 * - Depois de uma mudança de situação, só as colunas envolvidas são lidas de novo.
 * - Onde as colunas não cabem lado a lado, o quadro rola de lado dentro de si, e a página não. Ele
 *   pode ser rolado pelo teclado, e é por isso que recebe o foco.
 * - Os cartões também podem ser arrastados (task-drag.js).
 */
import { pagedList } from '../../shared/components/paged-list.js';
import { el, render } from '../../shared/utils/dom.js';
import { taskEntry } from './task-card.js';
import { createTaskDrag } from './task-drag.js';
import { TASK_STATUS_CODES, taskStatusPlural } from './task-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * Tarefas por página de uma coluna. Cinco colunas dividem a altura da página, então cada uma mostra
 * menos do que uma lista.
 */
const COLUMN_PAGE_SIZE = 10;

/**
 * A marca de cada coluna, na cor que a situação tem em toda a interface (components.css). Só
 * acompanha o nome da coluna, que é quem a diz.
 */
const MARKS = {
  TODO: 'nx-share--waiting',
  IN_PROGRESS: 'nx-share--progress',
  BLOCKED: 'nx-share--blocked',
  DONE: 'nx-share--done',
  CANCELED: 'nx-share--waiting nx-board__mark--hollow',
};

/** O que cada coluna diz quando não há nada nela. */
const EMPTY = {
  TODO: 'Nada a fazer por aqui.',
  IN_PROGRESS: 'Nenhuma tarefa em andamento.',
  BLOCKED: 'Nenhuma tarefa bloqueada.',
  DONE: 'Nenhuma tarefa concluída.',
  CANCELED: 'Nenhuma tarefa cancelada.',
};

/**
 * Escreve quantas tarefas uma coluna tem.
 *
 * @param {HTMLElement} target onde é escrito
 * @param {number} shown quantas há na primeira página
 * @param {boolean} more se há outras depois delas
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
 * Cria o quadro.
 *
 * @param {object} options
 * @param {(page: { status: TaskStatus, cursor: string | null, limit: number, signal: AbortSignal })
 *   => Promise<unknown>} options.loadPage lê uma página das tarefas em uma situação, com os outros
 *   filtros em uso
 * @param {import('./task-card.js').TaskActions} options.actions o que um cartão pede à tela
 * @param {(error: unknown) => boolean} options.onFailure perguntada primeiro sobre uma leitura que
 *   falhou (paged-list.js)
 * @returns {{
 *   element: HTMLElement,
 *   open: () => void,
 *   refresh: (statuses?: TaskStatus[]) => Promise<void>,
 *   cancel: () => void,
 * }} `refresh` lê de novo as colunas destas situações, ou todas, e termina quando elas estão
 * desenhadas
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
        // O número de antes ficaria ao lado de um erro, como se fosse atual.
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
          el('span', {
            className: `nx-board__mark ${MARKS[status]}`,
            attrs: { 'aria-hidden': 'true' },
          }),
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
