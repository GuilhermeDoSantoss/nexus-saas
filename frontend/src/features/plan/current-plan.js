/**
 * The plan in force in the organization on screen, until when, and how much of it is in use.
 *
 * What it must get right:
 *
 * - The plan, the limit, the usage and the period are the backend's. Nothing is calculated here
 *   but by how much the limit was passed, which is a difference between two numbers of the same
 *   answer.
 * - The limit counts the active projects of the whole organization. Somebody who reads only the
 *   projects they take part in sees fewer in the list, and the numbers here must not look like a
 *   mistake: they say what they cover.
 * - The end of a PRO period is an instant and not a day: the limit goes back to the one of FREE at
 *   that hour, so the hour is written.
 * - Above the limit nothing was lost, and it says so. This is the situation of an organization
 *   whose PRO period ended with more active projects than FREE allows.
 */
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { usageMeter, usageNote, usageSituation } from '../../shared/components/plan-usage.js';
import { statTiles } from '../../shared/components/stat-tiles.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { isPlanStatus, readPlanStatus } from './plan-api.js';

/** @typedef {import('./plan-api.js').PlanStatus} PlanStatus */
/** @typedef {import('./plan-api.js').Subscription} Subscription */
/** @typedef {import('../../shared/api/plan-usage-api.js').Usage} Usage */
/** @typedef {import('../../shared/components/stat-tiles.js').Tile} Tile */

/**
 * The three numbers of the plan: the limit, what is in use and what is left.
 *
 * Exported for its tests: what each number says it covers, and when it asks for attention, is the
 * rule of this card.
 *
 * @param {Usage} usage
 * @returns {Tile[]}
 */
export function usageTiles({ activeProjectLimit, activeProjects, slotsLeft, overLimit }) {
  const excess = activeProjects - activeProjectLimit;
  return [
    { label: 'Limite do plano', value: activeProjectLimit, note: 'Projetos ativos' },
    {
      label: 'Em uso',
      value: activeProjects,
      note: overLimit
        ? `Na organização inteira, ${excess} acima do limite`
        : 'Na organização inteira',
      attention: overLimit,
    },
    {
      label: 'Vagas disponíveis',
      value: slotsLeft,
      note: slotsLeft > 0 ? 'Para novos projetos' : 'Nenhum projeto novo pode ser criado',
      attention: slotsLeft <= 0,
    },
  ];
}

/** One label and value pair of the period. */
const detail = (term, value) =>
  el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el('dd', { className: 'nx-detail-list__value' }, [value]),
  ]);

/**
 * Which plan is in force and until when.
 *
 * @param {Subscription} subscription
 * @returns {HTMLElement}
 */
function planCard({ plan, period }) {
  return el(
    'section',
    { className: 'card nx-split__aside', attrs: { 'aria-labelledby': 'plan-title' } },
    [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Plano em vigor',
          attrs: { id: 'plan-title' },
        }),
        el('p', { className: 'nx-plan__name', text: plan }),
        el(
          'dl',
          { className: 'nx-detail-list' },
          period
            ? [
                detail('Início', dateElement(period.startsAt, { withTime: true })),
                detail('Fim', dateElement(period.endsAt, { withTime: true })),
              ]
            : [detail('Validade', 'Sem prazo')],
        ),
        el('p', {
          className: 'text-secondary mb-0',
          text: period
            ? 'Não há renovação automática. No fim do período, a organização volta ao FREE com projetos, dados e histórico preservados.'
            : 'O plano de toda organização enquanto não há um período PRO em vigor. Não tem custo.',
        }),
      ]),
    ],
  );
}

/**
 * How much of the plan is in use.
 *
 * @param {Usage} usage
 * @param {unknown} role the person's role, which changes what they are told to do at the limit
 * @returns {HTMLElement}
 */
function usageCard(usage, role) {
  return el(
    'section',
    { className: 'card nx-stats-card', attrs: { 'aria-labelledby': 'consumption-title' } },
    [
      el('div', { className: 'card-body' }, [
        el('h2', {
          className: 'card-title mb-0',
          text: 'Consumo',
          attrs: { id: 'consumption-title' },
        }),
      ]),
      statTiles(usageTiles(usage), { inset: true }),
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        usageMeter(usage),
        // The situation alone: that PRO allows more, and that it cannot be contracted yet, is what
        // the comparison right below this card says.
        usageNote(usageSituation(usage, role)),
      ]),
    ],
  );
}

/**
 * Creates the region with the plan in force and its usage.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the region asks of the page
 * @param {(subscription: Subscription) => void} context.onRead told which plan is in force, every
 *   time it is read
 * @returns {import('../../shared/components/loaded-region.js').LoadedRegion}
 */
export function createCurrentPlan({ organization, scope, page, onRead }) {
  return createLoadedRegion({
    loadingLabel: 'Carregando o plano e o consumo',
    unavailableText: 'O plano e o consumo não puderam ser lidos agora.',
    read: (signal) => readPlanStatus(scope, { signal }),
    accepts: isPlanStatus,
    draw(/** @type {PlanStatus} */ { subscription, usage }) {
      onRead(subscription);
      // The plan comes first in the document: on a narrow screen it is above its numbers, and
      // with room for both it sits beside them (layout.css).
      return [
        el('div', { className: 'nx-split' }, [
          planCard(subscription),
          usageCard(usage, organization.role),
        ]),
      ];
    },
    frame: (state) => [
      el('section', { className: 'card', attrs: { 'aria-labelledby': 'plan-title' } }, [
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Plano em vigor',
            attrs: { id: 'plan-title' },
          }),
          state,
        ]),
      ]),
    ],
    page,
  });
}
