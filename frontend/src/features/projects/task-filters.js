/**
 * How the tasks are being looked at: as a board or as a list, whose they are and, in the list, in
 * which state.
 *
 * The choice is kept in the address of the page, so a reload keeps it, a link carries it to
 * somebody else, and two tabs can look at the same project in two ways. "Minhas tarefas" is
 * written as `me` and not as an identifier: the link means the tasks of whoever opens it.
 *
 * The address is input like any other. It is read once, when the page opens, and whatever is not
 * a value this screen knows counts as absent: it never becomes part of a request.
 *
 * There is no filter for what is late nor for what has no assignee, because the API has none
 * (tasks-api.js): filtering the page on screen would leave out, without saying so, the tasks of
 * the other pages.
 */
import { selectField, selectOption } from '../../shared/components/fields.js';
import { el } from '../../shared/utils/dom.js';
import { isIdentityId } from '../../shared/utils/identifiers.js';
import { TASK_STATUS_CODES, isTaskStatus, taskStatusLabel } from './task-view.js';

/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** The assignee filter that means whoever is signed in. */
export const MINE = 'me';

/** From this width on, the columns of the board fit side by side (components.css). */
const ROOM_FOR_THE_BOARD = '(width >= 992px)';

/** The two ways to look at the tasks, in the order of the control. */
const VIEWS = [
  { view: 'board', option: 'Quadro' },
  { view: 'list', option: 'Lista' },
];

/**
 * @typedef {object} TaskSelection
 * @property {'board' | 'list'} view how the tasks are shown
 * @property {TaskStatus | null} status the state shown by the list; null for every state. The
 *   board shows a column for each state and does not use it
 * @property {string | null} assignee whose tasks: {@link MINE}, the identifier of a person, or
 *   null for everybody's
 */

/**
 * The selection the address names.
 *
 * With no view in the address, the board opens where its columns fit and the list everywhere
 * else: on a phone the board shows one column at a time and hides the others.
 *
 * @param {string} [search] the query string of the address; defaults to the current one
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
 * Writes the selection in the address, in place: going back leaves the page, it does not undo a
 * filter.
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
 * The control that chooses between the board and the list.
 *
 * @param {'board' | 'list'} selected the view on screen
 * @param {(view: 'board' | 'list') => void} onChange called with the view chosen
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
 * The filter by state, for the list.
 *
 * @param {TaskStatus | null} selected the state filtered by
 * @param {(status: TaskStatus | null) => void} onChange called with the state chosen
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
 * The filter by assignee.
 *
 * It starts with everybody's tasks, the person's own and, when the address names somebody else,
 * that person, so that what is being filtered is always written on the control. The other
 * participants of the project arrive later (`offer`).
 *
 * @param {object} options
 * @param {string | null} options.selected whose tasks are shown ({@link TaskSelection})
 * @param {string} options.ownId identifier of the signed-in person, who is "Minhas tarefas"
 * @param {(identityId: string) => string} options.nameOf the name a person is shown by
 * @param {(assignee: string | null) => void} options.onChange called with the choice
 * @returns {{ element: HTMLElement, offer: (identityIds: Iterable<string>) => void, clear: () => void }}
 *   `offer` lists the participants, keeping what is chosen; `clear` goes back to everybody's
 *   tasks without calling `onChange`
 */
export function assigneeFilter({ selected, ownId, nameOf, onChange }) {
  const { group, input } = selectField({
    idPrefix: 'tasks-filter',
    name: 'assignee',
    label: 'Responsável',
    choices: [],
  });

  /** Writes the choices, with `chosen` taken and always among them. */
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
