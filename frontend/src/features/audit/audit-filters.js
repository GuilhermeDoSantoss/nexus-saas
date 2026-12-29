/**
 * What of the audit trail is on screen: which type of item, which action, between which days, and
 * optionally one single item.
 *
 * The selection is kept in the address of the page, so a reload keeps it and a link carries it to
 * somebody else who reads the trail. The address is input like any other: it is read once, when
 * the page opens, and whatever is not a value this screen knows counts as absent and never
 * becomes part of a request.
 *
 * The filters are applied by a button and not at each change. A date typed on the keyboard passes
 * through other dates on its way ("20" is a year before "2026" is), and a period is two fields:
 * applied one by one, each step would ask the API for something nobody wanted.
 *
 * The days are the person's. The API takes instants, so a period from one day to another goes
 * from the start of the first to the end of the last, both included, where the person is.
 */
import { bindForm } from '../../shared/components/form.js';
import { selectField, selectOption, textField } from '../../shared/components/fields.js';
import { calendarDayBounds } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { RESOURCE_TYPES, isItemOf, resourceTypeOf, resourceTypeOfAction } from './audit-catalog.js';

/**
 * The days the filter takes. The trail starts after the first, and the limits are what keeps a
 * year with a digit missing, or one too many, from being a date.
 */
const FIRST_DAY = '2000-01-01';
const LAST_DAY = '2099-12-31';

/**
 * @typedef {object} AuditSelection
 * @property {string | null} type the type of item, as the backend names it; null for every type
 * @property {string | null} action the action, as the backend names it; null for every action
 * @property {string | null} item the identifier of one item of that type; null for all of them
 * @property {string | null} from the first day, `AAAA-MM-DD`; null for no start
 * @property {string | null} to the last day, included, `AAAA-MM-DD`; null for no end
 */

/** @type {AuditSelection} */
export const NOTHING_SELECTED = { type: null, action: null, item: null, from: null, to: null };

/**
 * Whether a selection leaves events out.
 *
 * @param {AuditSelection} selection
 * @returns {boolean}
 */
export function isFiltered(selection) {
  return Object.values(selection).some((value) => value !== null);
}

/** A day the filter takes, or null. Days written this way compare as text. */
function dayOf(value) {
  return value !== null &&
    value >= FIRST_DAY &&
    value <= LAST_DAY &&
    calendarDayBounds(value) !== null
    ? value
    : null;
}

/**
 * The selection the address names.
 *
 * Read so that it can always be shown by the fields and answered by the API: an action of another
 * type, an item without its type and a period that ends before it starts count as absent.
 *
 * @param {string} [search] the query string of the address; defaults to the current one
 * @returns {AuditSelection}
 */
export function auditSelectionInAddress(search = window.location.search) {
  const query = new URLSearchParams(search);
  const type = resourceTypeOf(query.get('type'));
  const action = query.get('action');
  const actionType = resourceTypeOfAction(action);
  const item = query.get('item')?.toLowerCase();
  const from = dayOf(query.get('from'));
  const to = dayOf(query.get('to'));
  const backwards = from !== null && to !== null && from > to;
  return {
    type: type?.code ?? null,
    action: actionType !== null && (type === null || type === actionType) ? action : null,
    item: type !== null && type.history !== null && isItemOf(type, item) ? item : null,
    from: backwards ? null : from,
    to: backwards ? null : to,
  };
}

/**
 * Writes the selection in the address, in place: going back leaves the page, it does not undo a
 * filter.
 *
 * @param {AuditSelection} selection
 * @returns {void}
 */
export function keepAuditSelection(selection) {
  const query = new URLSearchParams(window.location.search);
  for (const [name, value] of Object.entries(selection)) {
    if (value === null) {
      query.delete(name);
    } else {
      query.set(name, value);
    }
  }
  window.history.replaceState(window.history.state, '', `${window.location.pathname}?${query}`);
}

/**
 * The selection as the API takes it.
 *
 * @param {AuditSelection} selection
 * @returns {{ resourceType: string | null, action: string | null, resourceId: string | null, from: string | null, to: string | null }}
 *   `from` is the first moment of the first day, and `to` the first moment after the last
 */
export function auditQuery({ type, action, item, from, to }) {
  return {
    resourceType: type,
    action,
    resourceId: item,
    from: from === null ? null : (calendarDayBounds(from)?.start ?? null),
    to: to === null ? null : (calendarDayBounds(to)?.end ?? null),
  };
}

/** What to say about a date field that holds something and is not a date the filter takes. */
function dayProblem(input) {
  if (input.validity.badInput) {
    // Half a date reads as no date at all, and the list would silently ignore it.
    return 'Complete a data, com dia, mês e ano, ou apague o campo.';
  }
  return input.value !== '' && dayOf(input.value) === null
    ? 'Informe uma data entre os anos 2000 e 2099.'
    : null;
}

/**
 * Creates the form of the filters.
 *
 * @param {object} options
 * @param {AuditSelection} options.selection what is selected when the page opens
 * @param {(selection: Omit<AuditSelection, 'item'>) => void} options.onApply called with what the
 *   person asked for, already checked
 * @param {() => void} options.onClear called when the person asks for every event again
 * @returns {{ element: HTMLFormElement, reset: () => void, focus: () => void }} `reset` empties the
 *   fields without asking for anything; `focus` takes the focus to the first of them
 */
export function auditFilterForm({ selection, onApply, onClear }) {
  const type = selectField({
    idPrefix: 'audit-filter',
    name: 'type',
    label: 'Recurso',
    choices: [
      { value: '', label: 'Todos os recursos' },
      ...RESOURCE_TYPES.map(({ code, filter }) => ({ value: code, label: filter })),
    ],
  });
  const action = selectField({
    idPrefix: 'audit-filter',
    name: 'action',
    label: 'Ação',
    choices: [],
  });
  const day = (name, label) =>
    textField({
      idPrefix: 'audit-filter',
      name,
      label,
      type: 'date',
      attrs: { required: false, min: FIRST_DAY, max: LAST_DAY },
    });
  const from = day('from', 'De');
  const to = day('to', 'Até');

  /**
   * Offers the actions of the type chosen, or all of them by type, and keeps the one that is
   * chosen while it is still among them.
   *
   * @param {string} chosen the action to take; empty for every action
   */
  function offerActions(chosen) {
    const only = resourceTypeOf(type.input.value);
    const optionsOf = (resource) =>
      Object.entries(resource.actions).map(([value, label]) => selectOption({ value, label }));
    action.input.replaceChildren(
      selectOption({ value: '', label: 'Todas as ações' }),
      ...(only === null
        ? RESOURCE_TYPES.map((resource) =>
            el('optgroup', { attrs: { label: resource.filter } }, optionsOf(resource)),
          )
        : optionsOf(only)),
    );
    const offered = only === null || Object.hasOwn(only.actions, chosen);
    action.input.value = offered ? chosen : '';
  }

  /** Puts a selection in the fields. */
  function show(shown) {
    type.input.value = shown.type ?? '';
    offerActions(shown.action ?? '');
    from.input.value = shown.from ?? '';
    to.input.value = shown.to ?? '';
  }
  show(selection);
  type.input.addEventListener('change', () => offerActions(action.input.value));

  const clear = el('button', {
    className: 'btn btn-secondary',
    text: 'Limpar filtros',
    attrs: { type: 'button' },
  });
  const element = /** @type {HTMLFormElement} */ (
    el(
      'form',
      {
        className: 'nx-stack nx-stack--sm',
        // Out of the live region of the page: a problem of a field is announced by the field that
        // takes the focus, and not a second time because the form changed.
        attrs: { novalidate: true, 'aria-label': 'Filtros do histórico', 'aria-live': 'off' },
      },
      [
        el('div', { className: 'nx-filters' }, [type.group, action.group, from.group, to.group]),
        el('div', { className: 'nx-form-actions' }, [
          el('button', {
            className: 'btn btn-primary',
            text: 'Filtrar',
            attrs: { type: 'submit' },
          }),
          clear,
        ]),
      ],
    )
  );
  const { clearErrors } = bindForm(element, {
    validate() {
      const problems = /** @type {Record<string, string>} */ ({});
      const fromIssue = dayProblem(from.input);
      const toIssue = dayProblem(to.input);
      if (fromIssue) {
        problems.from = fromIssue;
      }
      if (toIssue) {
        problems.to = toIssue;
      } else if (!fromIssue && to.input.value && from.input.value > to.input.value) {
        problems.to = 'A data final vem antes da inicial.';
      }
      return problems;
    },
    submit: async () => ({
      type: type.input.value || null,
      action: action.input.value || null,
      from: from.input.value || null,
      to: to.input.value || null,
    }),
    onSuccess: (chosen) => onApply(/** @type {Omit<AuditSelection, 'item'>} */ (chosen)),
  });

  /** Empties the fields, with what was wrong with what they had. */
  function reset() {
    clearErrors();
    show(NOTHING_SELECTED);
  }
  clear.addEventListener('click', () => {
    reset();
    onClear();
  });

  return { element, reset, focus: () => type.input.focus() };
}
