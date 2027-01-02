/**
 * A lista: as tarefas de um projeto uma abaixo da outra, as mais novas primeiro, com a situação
 * escrita em cada uma.
 *
 * Ela não é um quadro menor. Tudo o que o quadro faz é feito aqui com os mesmos botões e o mesmo
 * diálogo, e é ela que abre por padrão onde as colunas não cabem (task-filters.js).
 */
import { ListChecks, SearchX } from 'lucide';
import { emptyState } from '../../shared/components/empty-state.js';
import { pagedList } from '../../shared/components/paged-list.js';
import { el } from '../../shared/utils/dom.js';
import { taskEntry } from './task-card.js';

/** @typedef {import('./tasks-api.js').Task} Task */

/**
 * Cria a lista.
 *
 * @param {object} options
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) =>
 *   Promise<unknown>} options.loadPage lê uma página das tarefas, com os filtros em uso
 * @param {import('./task-card.js').TaskActions} options.actions o que um item pede à tela
 * @param {(error: unknown) => boolean} options.onFailure perguntada primeiro sobre uma leitura que
 *   falhou (paged-list.js)
 * @param {boolean} options.filtered se há um filtro em uso: uma lista vazia então diz isso
 * @param {() => string} options.emptyText o que dizer de um projeto sem nenhuma tarefa; perguntado
 *   quando é mostrado, porque quem pode criar uma depende de o projeto estar ativo
 * @param {() => void} options.onClearFilters mostra todas as tarefas de novo
 * @returns {{
 *   element: HTMLElement,
 *   open: () => void,
 *   refresh: () => Promise<void>,
 *   cancel: () => void,
 * }} `refresh` termina quando a lista está desenhada
 */
export function createTaskList({
  loadPage,
  actions,
  onFailure,
  filtered,
  emptyText,
  onClearFilters,
}) {
  /** O que uma lista vazia mostra quando o motivo podem ser os filtros. */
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
