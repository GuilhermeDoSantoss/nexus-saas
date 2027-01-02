/**
 * O que da trilha de auditoria está na tela: que tipo de item, que ação, entre que dias e, se for o
 * caso, um único item.
 *
 * A seleção fica no endereço da página, então uma recarga a mantém e um link a leva a outra pessoa
 * que leia a trilha. O endereço é uma entrada como qualquer outra: é lido uma vez, quando a página
 * abre, e o que não for um valor que esta tela conhece conta como ausente e nunca vira parte de uma
 * requisição.
 *
 * Os filtros são aplicados por um botão, e não a cada mudança. Uma data digitada passa por outras
 * no caminho ("20" é um ano antes de "2026"), e um período são dois campos: aplicados um a um, cada
 * passo pediria à API algo que ninguém queria.
 *
 * Os dias são os da pessoa. A API recebe instantes, então um período de um dia a outro vai do
 * começo do primeiro ao fim do último, os dois incluídos, onde a pessoa está.
 */
import { bindForm } from '../../shared/components/form.js';
import { selectField, selectOption, textField } from '../../shared/components/fields.js';
import { calendarDayBounds } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { RESOURCE_TYPES, isItemOf, resourceTypeOf, resourceTypeOfAction } from './audit-catalog.js';

/**
 * Os dias que o filtro aceita. A trilha começa depois do primeiro, e são os limites que impedem um
 * ano com um dígito a menos, ou a mais, de ser uma data.
 */
const FIRST_DAY = '2000-01-01';
const LAST_DAY = '2099-12-31';

/**
 * @typedef {object} AuditSelection
 * @property {string | null} type o tipo de item, com o nome do backend; null para todos
 * @property {string | null} action a ação, com o nome do backend; null para todas
 * @property {string | null} item o identificador de um item daquele tipo; null para todos
 * @property {string | null} from o primeiro dia, `AAAA-MM-DD`; null para nenhum começo
 * @property {string | null} to o último dia, incluído, `AAAA-MM-DD`; null para nenhum fim
 */

/** @type {AuditSelection} */
export const NOTHING_SELECTED = { type: null, action: null, item: null, from: null, to: null };

/**
 * Diz se uma seleção deixa eventos de fora.
 *
 * @param {AuditSelection} selection
 * @returns {boolean}
 */
export function isFiltered(selection) {
  return Object.values(selection).some((value) => value !== null);
}

/** Um dia que o filtro aceita, ou null. Dias escritos assim se comparam como texto. */
function dayOf(value) {
  return value !== null &&
    value >= FIRST_DAY &&
    value <= LAST_DAY &&
    calendarDayBounds(value) !== null
    ? value
    : null;
}

/**
 * A seleção que o endereço nomeia.
 *
 * Lida de modo que os campos sempre possam mostrá-la e a API respondê-la: uma ação de outro tipo,
 * um item sem o tipo dele e um período que termina antes de começar contam como ausentes.
 *
 * @param {string} [search] a parte de consulta do endereço; por padrão, a atual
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
 * Escreve a seleção no endereço, no lugar da anterior: voltar sai da página, e não desfaz um
 * filtro.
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
 * A seleção como a API a recebe.
 *
 * @param {AuditSelection} selection
 * @returns {{ resourceType: string | null, action: string | null, resourceId: string | null, from:
 *   string | null, to: string | null }} `from` é o primeiro momento do primeiro dia, e `to`, o
 *   primeiro momento depois do último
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

/** O que dizer de um campo de data que tem algo e não é uma data que o filtro aceita. */
function dayProblem(input) {
  if (input.validity.badInput) {
    // Meia data é lida como data nenhuma, e a lista a ignoraria sem dizer.
    return 'Complete a data, com dia, mês e ano, ou apague o campo.';
  }
  return input.value !== '' && dayOf(input.value) === null
    ? 'Informe uma data entre os anos 2000 e 2099.'
    : null;
}

/**
 * Cria o formulário dos filtros.
 *
 * @param {object} options
 * @param {AuditSelection} options.selection o que está selecionado quando a página abre
 * @param {(selection: Omit<AuditSelection, 'item'>) => void} options.onApply chamada com o que a
 *   pessoa pediu, já conferido
 * @param {() => void} options.onClear chamada quando a pessoa pede todos os eventos de novo
 * @returns {{ element: HTMLFormElement, reset: () => void, focus: () => void }} `reset` esvazia os
 *   campos sem pedir nada; `focus` leva o foco ao primeiro deles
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
   * Oferece as ações do tipo escolhido, ou todas elas por tipo, e mantém a que está escolhida
   * enquanto ela ainda está entre elas.
   *
   * @param {string} chosen a ação a escolher; vazia para todas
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

  /** Põe uma seleção nos campos. */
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
        // Fora da região viva da página: um problema de um campo é anunciado pelo campo que recebe
        // o foco, e não outra vez porque o formulário mudou.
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

  /** Esvazia os campos, junto do que havia de errado com o que tinham. */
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
