/**
 * O plano em vigor na organização da tela, até quando, e quanto dele está em uso.
 *
 * O que precisa acertar:
 *
 * - O plano, o limite, o consumo e o período são do backend. Aqui só se calcula por quanto o limite
 *   foi passado, que é a diferença entre dois números da mesma resposta.
 * - O limite conta os projetos ativos da organização inteira. Quem só lê os projetos de que
 *   participa vê menos na lista, e os números daqui não podem parecer um engano: eles dizem o que
 *   contam.
 * - O fim de um período PRO é um instante, e não um dia: o limite volta a ser o do FREE naquela
 *   hora, e por isso a hora é escrita.
 * - Acima do limite nada se perdeu, e a tela diz isso. É a situação de uma organização cujo período
 *   PRO terminou com mais projetos ativos do que o FREE permite.
 */
import { CirclePlus, FolderKanban, Gauge } from 'lucide';
import { detailItem } from '../../shared/components/detail-list.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { usageMeter, usageNote, usageSituation } from '../../shared/components/plan-usage.js';
import { statTiles } from '../../shared/components/stat-tiles.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { isPlanStatus, readPlanStatus } from './plan-api.js';

/** @typedef {import('./plan-api.js').PlanStatus} PlanStatus */
/** @typedef {import('../../shared/api/subscription-api.js').Subscription} Subscription */
/** @typedef {import('../../shared/api/plan-usage-api.js').Usage} Usage */
/** @typedef {import('../../shared/components/stat-tiles.js').Tile} Tile */

/**
 * Os três números do plano: o limite, o que está em uso e o que sobra.
 *
 * Exportada para os testes: o que cada número diz que conta, e quando ele pede atenção, é a regra
 * deste cartão.
 *
 * @param {Usage} usage
 * @returns {Tile[]}
 */
export function usageTiles({ activeProjectLimit, activeProjects, slotsLeft, overLimit }) {
  const excess = activeProjects - activeProjectLimit;
  return [
    {
      label: 'Limite do plano',
      iconNode: Gauge,
      value: activeProjectLimit,
      note: 'Projetos ativos',
    },
    {
      label: 'Em uso',
      iconNode: FolderKanban,
      value: activeProjects,
      note: overLimit
        ? `Na organização inteira, ${excess} acima do limite`
        : 'Na organização inteira',
      attention: overLimit,
    },
    {
      label: 'Vagas disponíveis',
      iconNode: CirclePlus,
      value: slotsLeft,
      note: slotsLeft > 0 ? 'Para novos projetos' : 'Nenhum projeto novo pode ser criado',
      attention: slotsLeft <= 0,
    },
  ];
}

/**
 * Qual plano está em vigor e até quando.
 *
 * @param {Subscription} subscription
 * @returns {HTMLElement}
 */
function planCard({ plan, period }) {
  return el(
    'section',
    {
      // O PRO tem uma superfície só dele; o FREE é um cartão como os outros.
      className: `card nx-split__aside${period ? ' nx-pro-surface' : ''}`,
      attrs: { 'aria-labelledby': 'plan-title' },
    },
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
                detailItem('Início', dateElement(period.startsAt, { withTime: true })),
                detailItem('Fim', dateElement(period.endsAt, { withTime: true })),
              ]
            : [detailItem('Validade', 'Sem prazo')],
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
 * Quanto do plano está em uso.
 *
 * @param {Usage} usage
 * @param {unknown} role o papel da pessoa, que muda o que ela pode fazer quando chega ao limite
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
        // Só a situação: que o PRO permite mais, e como contratá-lo, é o que a comparação logo
        // abaixo diz.
        usageNote(usageSituation(usage, role)),
      ]),
    ],
  );
}

/**
 * Cria a parte com o plano em vigor e o consumo.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization a
 *   organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope por
 *   onde vão todas as requisições da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que esta parte pede à página
 * @param {(subscription: Subscription) => void} context.onRead avisado de qual plano está em vigor,
 *   a cada leitura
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
      // O plano vem primeiro no documento: em tela estreita ele fica acima dos números, e com
      // espaço para os dois fica ao lado (layout.css).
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
