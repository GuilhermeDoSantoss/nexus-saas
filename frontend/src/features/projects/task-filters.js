/**
 * Como as tarefas estão sendo vistas: em quadro ou em lista, de quem são e, na lista, em que
 * situação.
 *
 * A escolha fica no endereço da página, então uma recarga a mantém, um link a leva a outra pessoa,
 * e duas abas podem ver o mesmo projeto de dois jeitos. "Minhas tarefas" é escrito como `me`, e não
 * como um identificador: o link quer dizer as tarefas de quem o abrir.
 *
 * O endereço é uma entrada como qualquer outra. É lido uma vez, quando a página abre, e o que não
 * for um valor que esta tela conhece conta como ausente: nunca vira parte de uma requisição.
 *
 * Não há filtro para o que está atrasado nem para o que não tem responsável, porque a API não tem
 * nenhum (tasks-api.js): filtrar a página na tela deixaria de fora, sem dizer, as tarefas das
 * outras páginas.
 */
import { selectField, selectOption } from '../../shared/components/fields.js';
import { el } from '../../shared/utils/dom.js';
import { isIdentityId } from '../../shared/utils/identifiers.js';
import { TASK_STATUS_CODES, isTaskStatus, taskStatusLabel } from './task-view.js';

/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** O filtro por responsável que quer dizer quem está conectado. */
export const MINE = 'me';

/** A partir desta largura, as colunas do quadro cabem lado a lado (components.css). */
const ROOM_FOR_THE_BOARD = '(width >= 992px)';

/** As duas formas de ver as tarefas, na ordem do controle. */
const VIEWS = [
  { view: 'board', option: 'Quadro' },
  { view: 'list', option: 'Lista' },
];

/**
 * @typedef {object} TaskSelection
 * @property {'board' | 'list'} view como as tarefas são mostradas
 * @property {TaskStatus | null} status a situação que a lista mostra; null para todas. O quadro
 *   mostra uma coluna para cada uma e não usa este campo
 * @property {string | null} assignee de quem são as tarefas: {@link MINE}, o identificador de uma
 *   pessoa, ou null para as de todos
 */

/**
 * A seleção que o endereço nomeia.
 *
 * Sem uma forma de ver no endereço, o quadro abre onde as colunas cabem e a lista em todo o resto:
 * em um celular, o quadro mostra uma coluna por vez e esconde as outras.
 *
 * @param {string} [search] a parte de consulta do endereço; por padrão, a atual
 * @returns {TaskSelection}
 */
export function taskSelectionInAddress(search = window.location.search) {
  const query = new URLSearchParams(search);
  const view = query.get('view');
  const status = query.get('status');
  const assignee = query.get('assignee');
  return {
    view:
      view === 'board' || view === 'list'
        ? view
        : window.matchMedia(ROOM_FOR_THE_BOARD).matches
          ? 'board'
          : 'list',
    status: isTaskStatus(status) ? status : null,
    assignee: assignee === MINE || isIdentityId(assignee) ? assignee.toLowerCase() : null,
  };
}

/**
 * Escreve a seleção no endereço, no lugar da anterior: voltar sai da página, e não desfaz um
 * filtro.
 *
 * @param {TaskSelection} selection
 * @returns {void}
 */
export function keepTaskSelection({ view, status, assignee }) {
  const query = new URLSearchParams(window.location.search);
  for (const [name, value] of Object.entries({ view, status, assignee })) {
    if (value === null) {
      query.delete(name);
    } else {
      query.set(name, value);
    }
  }
  window.history.replaceState(window.history.state, '', `${window.location.pathname}?${query}`);
}

/**
 * O controle que escolhe entre o quadro e a lista.
 *
 * @param {'board' | 'list'} selected a forma que está na tela
 * @param {(view: 'board' | 'list') => void} onChange chamada com a forma escolhida
 * @returns {HTMLElement}
 */
export function viewSwitch(selected, onChange) {
  const group = el('fieldset', { className: 'nx-segmented' }, [
    el('legend', { className: 'visually-hidden', text: 'Forma de ver as tarefas' }),
    ...VIEWS.flatMap(({ view, option }) => [
      el('input', {
        className: 'nx-segmented__input',
        attrs: {
          id: `tasks-view-${view}`,
          type: 'radio',
          name: 'tasks-view',
          value: view,
          checked: view === selected,
        },
      }),
      el('label', {
        className: 'nx-segmented__option',
        text: option,
        attrs: { for: `tasks-view-${view}` },
      }),
    ]),
  ]);
  group.addEventListener('change', (event) => {
    const { value } = /** @type {HTMLInputElement} */ (event.target);
    onChange(value === 'board' ? 'board' : 'list');
  });
  return group;
}

/**
 * O filtro por situação, para a lista.
 *
 * @param {TaskStatus | null} selected a situação filtrada
 * @param {(status: TaskStatus | null) => void} onChange chamada com a situação escolhida
 * @returns {HTMLElement}
 */
export function statusFilter(selected, onChange) {
  const { group, input } = selectField({
    idPrefix: 'tasks-filter',
    name: 'status',
    label: 'Situação',
    choices: [
      { value: '', label: 'Todas as situações' },
      ...TASK_STATUS_CODES.map((status) => ({ value: status, label: taskStatusLabel(status) })),
    ],
    selected: selected ?? '',
  });
  input.addEventListener('change', () => onChange(isTaskStatus(input.value) ? input.value : null));
  return group;
}

/**
 * O filtro por responsável.
 *
 * Ele começa com as tarefas de todos, as da própria pessoa e, quando o endereço nomeia outra, essa
 * pessoa, para o que está sendo filtrado estar sempre escrito no controle. Os outros participantes
 * do projeto chegam depois (`offer`).
 *
 * @param {object} options
 * @param {string | null} options.selected de quem são as tarefas mostradas ({@link TaskSelection})
 * @param {string} options.ownId o identificador da pessoa conectada, que é "Minhas tarefas"
 * @param {(identityId: string) => string} options.nameOf o nome por que uma pessoa é mostrada
 * @param {(assignee: string | null) => void} options.onChange chamada com a escolha
 * @returns {{ element: HTMLElement, offer: (identityIds: Iterable<string>) => void, clear: () =>
 *   void }} `offer` lista os participantes, mantendo o que está escolhido; `clear` volta às tarefas
 *   de todos sem chamar `onChange`
 */
export function assigneeFilter({ selected, ownId, nameOf, onChange }) {
  const { group, input } = selectField({
    idPrefix: 'tasks-filter',
    name: 'assignee',
    label: 'Responsável',
    choices: [],
  });

  /** Escreve as opções, com `chosen` escolhida e sempre entre elas. */
  function write(identityIds, chosen) {
    const others = new Set(identityIds);
    others.delete(ownId);
    if (isIdentityId(chosen)) {
      others.add(chosen);
    }
    const people = Array.from(others, (id) => ({ value: id, label: nameOf(id) })).sort((a, b) =>
      a.label.localeCompare(b.label, 'pt-BR'),
    );
    input.replaceChildren(
      ...[
        { value: '', label: 'Todos os responsáveis' },
        { value: MINE, label: 'Minhas tarefas' },
        ...people,
      ].map((choice) => selectOption(choice)),
    );
    input.value = chosen;
  }

  write([], selected ?? '');
  input.addEventListener('change', () => onChange(input.value || null));
  return {
    element: group,
    offer: (identityIds) => write(identityIds, input.value),
    clear: () => {
      input.value = '';
    },
  };
}
