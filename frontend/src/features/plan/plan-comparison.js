/**
 * FREE and PRO side by side, and the contracting of PRO.
 *
 * What it must get right:
 *
 * - The numbers of the offer are written once (shared/utils/plans.js). The comparison does not
 *   wait for the backend, and stays on screen when the plan in force could not be read: it only
 *   does not say which of the two it is.
 * - Everybody compares; only a proprietário contracts. For the other roles the page says who does,
 *   instead of leaving them looking for a button.
 * - It promises nothing the product does not do. PRO cannot be contracted in the interface yet, so
 *   there is no button that leads nowhere: the place of the contracting says so to every role,
 *   because who is told only "ask the proprietário" would send them after something that does not
 *   exist. The checkout (WEB-09) puts the way to it here, for the proprietário and under the same
 *   rule of the period.
 * - While a PRO period is in force there is nothing to contract: there is no early renewal, and
 *   the proprietário reads when a new contracting becomes possible.
 */
import { formatDateTime } from '../../shared/utils/dates.js';
import { el, render } from '../../shared/utils/dom.js';
import { formatReais } from '../../shared/utils/money.js';
import { canContractPlan } from '../../shared/utils/permissions.js';
import { PLANS } from '../../shared/utils/plans.js';

/** @typedef {import('./plan-api.js').Subscription} Subscription */

/** @typedef {keyof typeof PLANS} PlanCode */

/** The plans, in the order they are shown. */
const PLAN_CODES = /** @type {PlanCode[]} */ (['FREE', 'PRO']);

/**
 * What is compared: the question, and the answer of each plan.
 *
 * @type {Array<{ topic: string, FREE: string, PRO: string }>}
 */
const TOPICS = [
  {
    topic: 'Projetos ativos',
    FREE: `Até ${PLANS.FREE.activeProjectLimit}`,
    PRO: `Até ${PLANS.PRO.activeProjectLimit}`,
  },
  { topic: 'Preço', FREE: 'Sem custo', PRO: formatReais(PLANS.PRO.priceInCents) },
  { topic: 'Pagamento', FREE: 'Não há', PRO: 'Único, sem renovação automática' },
  {
    topic: 'Validade',
    FREE: 'Sem prazo',
    PRO: `${PLANS.PRO.periodInDays} dias a partir da confirmação do pagamento`,
  },
  {
    topic: 'No fim do período',
    FREE: 'Não se aplica',
    PRO: 'Volta ao FREE, com projetos, dados e histórico preservados',
  },
];

/** True for every role, until the checkout exists (WEB-09). */
const NOT_AVAILABLE_YET = 'A contratação pelo Nexus ainda não está disponível.';

/**
 * What a person reads about contracting PRO.
 *
 * Exported for its tests: who contracts and when there is something to contract are business rules
 * (GOV-38).
 *
 * @param {unknown} role the person's role in the organization
 * @param {Subscription | null} subscription the plan in force, or null while it is not known
 * @returns {string}
 */
export function contractingText(role, subscription) {
  if (!canContractPlan(role)) {
    return `Quem contrata o PRO é quem tem o papel de Proprietário nesta organização. ${NOT_AVAILABLE_YET}`;
  }
  if (subscription?.period) {
    return `O PRO está em vigor até ${formatDateTime(subscription.period.endsAt)}. Uma nova contratação só é possível depois do fim do período.`;
  }
  return `Só quem tem o papel de Proprietário contrata o PRO, e esse é o seu papel nesta organização. ${NOT_AVAILABLE_YET}`;
}

/**
 * Creates the comparison.
 *
 * @param {object} options
 * @param {unknown} options.role the person's role in the organization
 * @returns {{ element: HTMLElement, showCurrent: (subscription: Subscription) => void }}
 *   `element` is the card, complete without knowing the plan in force; `showCurrent` marks it
 */
export function createPlanComparison({ role }) {
  /** The cells of each plan, heading first, to be marked when the plan is known. */
  const cells = /** @type {Record<PlanCode, HTMLElement[]>} */ ({ FREE: [], PRO: [] });

  /** Creates a cell of a plan and keeps it. */
  function planCell(plan, tag, options, children) {
    const cell = el(tag, options, children);
    cells[plan].push(cell);
    return cell;
  }

  /** Where the mark of the plan in force is written, in the heading of each plan. */
  const marks = { FREE: el('span'), PRO: el('span') };

  const contracting = el('p', { className: 'mb-0' });

  const table = el('table', { className: 'table nx-plan-table' }, [
    el('caption', { className: 'visually-hidden', text: 'O que cada plano oferece' }),
    el('thead', {}, [
      el('tr', {}, [
        // The column of the topics needs a name for a screen reader; whoever sees the table reads
        // what it is from its cells.
        el('th', { attrs: { scope: 'col' } }, [
          el('span', { className: 'visually-hidden', text: 'Condição' }),
        ]),
        ...PLAN_CODES.map((plan) =>
          planCell(plan, 'th', { attrs: { scope: 'col' } }, [
            el('span', { className: 'nx-plan-table__heading' }, [
              el('span', { text: plan }),
              marks[plan],
            ]),
          ]),
        ),
      ]),
    ]),
    el(
      'tbody',
      {},
      TOPICS.map((row) =>
        el('tr', {}, [
          el('th', { text: row.topic, attrs: { scope: 'row' } }),
          ...PLAN_CODES.map((plan) => planCell(plan, 'td', { text: row[plan] })),
        ]),
      ),
    ),
  ]);

  /** @param {Subscription | null} subscription the plan in force, or null while it is not known */
  function show(subscription) {
    for (const plan of PLAN_CODES) {
      const inForce = plan === subscription?.plan;
      render(
        marks[plan],
        inForce && el('span', { className: 'badge nx-badge nx-badge--primary', text: 'Em vigor' }),
      );
      for (const cell of cells[plan]) {
        cell.classList.toggle('nx-plan-table__current', inForce);
      }
    }
    render(contracting, contractingText(role, subscription));
  }
  show(null);

  return {
    element: el(
      'section',
      // Out of the region of the page that announces its content, like the regions that load:
      // marking the plan in force must not make a screen reader read the whole comparison.
      { className: 'card', attrs: { 'aria-labelledby': 'comparison-title', 'aria-live': 'off' } },
      [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'FREE e PRO',
            attrs: { id: 'comparison-title' },
          }),
          el('p', {
            className: 'text-secondary mb-0',
            text: 'A diferença é o número de projetos ativos: os recursos são os mesmos nos dois planos.',
          }),
        ]),
        table,
        el('div', { className: 'card-body nx-plan-contracting' }, [
          el('div', { className: 'nx-section-header' }, [
            el('h3', { className: 'nx-plan-contracting__title', text: 'Contratação do PRO' }),
            el('span', {
              className: 'badge nx-badge nx-badge--warning',
              text: 'Ainda não disponível',
            }),
          ]),
          contracting,
          el('p', {
            className: 'nx-plan-contracting__note',
            text: 'O valor do PRO é o definido para a homologação do produto. Nenhuma cobrança é feita nesta versão.',
          }),
        ]),
      ],
    ),
    showCurrent: show,
  };
}
