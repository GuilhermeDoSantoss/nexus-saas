/**
 * O consumo do plano da organização na tela: quantos projetos ativos ela tem e quantos o plano em
 * vigor permite.
 *
 * Um cartão de duas páginas, a dos projetos da organização e a visão geral dela, e as peças de que
 * ele é feito (o medidor e o que a situação significa), que a página do plano mostra com mais
 * espaço (features/plan). Todo papel lê o consumo (`GET /usage`), e nada nele é financeiro. O que
 * precisa estar certo:
 *
 * - Os números são os do backend, lidos quando a página abre e outra vez depois de toda alteração
 *   que pode tê-los mudado (um projeto criado ou arquivado). Nada é contado aqui.
 * - No limite, o cartão diz o que libera uma vaga (arquivar um projeto). Contratar cabe só ao
 *   proprietário, então só ele lê que o PRO permite mais e onde o contrata.
 * - Acima do limite (um período do PRO que terminou com mais projetos ativos do que o FREE
 *   permite), ele diz que nada foi excluído e quando as criações voltam.
 * - O cartão é uma cortesia ao lado do resto da página. A falha em lê-lo aparece nele e não
 *   substitui mais nada (loaded-region.js); uma alteração que move os números é anunciada pelo
 *   próprio aviso, e não pelo cartão.
 */
import { isUsage, readUsage } from '../api/plan-usage-api.js';
import { planAddress } from '../utils/app-routes.js';
import { el } from '../utils/dom.js';
import { canContractPlan, canManageProject } from '../utils/permissions.js';
import { PLANS } from '../utils/plans.js';
import { createLoadedRegion } from './loaded-region.js';

/** @typedef {import('../api/plan-usage-api.js').Usage} Usage */

/**
 * @typedef {object} UsageGuidance
 * @property {'neutral' | 'warning'} tone `warning` quando nenhum projeto pode ser criado agora
 * @property {string[]} lines o que os números significam, um parágrafo em cada
 */

/** "1 projeto ativo", "3 projetos ativos". */
const activeProjects = (count) => (count === 1 ? '1 projeto ativo' : `${count} projetos ativos`);

/**
 * O que os números significam, pela situação do plano e pelo papel da pessoa: quantas vagas restam,
 * ou por que não há nenhuma e o que libera uma.
 *
 * O texto de cada situação e de cada papel é regra de negócio, o mesmo onde quer que o consumo
 * apareça.
 *
 * @param {Usage} usage o consumo como a API o respondeu
 * @param {unknown} role o papel da pessoa na organização
 * @returns {UsageGuidance}
 */
export function usageSituation(usage, role) {
  const manages = canManageProject(role);
  if (usage.overLimit) {
    return {
      tone: 'warning',
      lines: [
        `Esta organização está acima do limite do plano: ${activeProjects(usage.activeProjects)} para um limite de ${usage.activeProjectLimit}. Nada foi apagado, e os projetos existentes continuam funcionando.`,
        manages
          ? 'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite: arquive os que não estão mais em uso.'
          : 'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite.',
      ],
    };
  }
  if (usage.slotsLeft <= 0) {
    return {
      tone: 'warning',
      lines: [
        manages
          ? 'O limite de projetos ativos do plano foi atingido. Para criar outro, arquive um projeto que não esteja mais em uso: o arquivamento libera a vaga.'
          : 'O limite de projetos ativos do plano foi atingido. Arquivar um projeto libera a vaga para um novo.',
      ],
    };
  }
  return {
    tone: 'neutral',
    lines: [
      usage.slotsLeft === 1
        ? 'Resta 1 vaga para um novo projeto. Projetos arquivados não contam no limite.'
        : `Restam ${usage.slotsLeft} vagas para novos projetos. Projetos arquivados não contam no limite.`,
    ],
  };
}

/**
 * O que o cartão diz abaixo dos números: a situação e, para um proprietário com o plano cheio, que
 * o PRO permite mais.
 *
 * @param {Usage} usage o consumo como a API o respondeu
 * @param {unknown} role o papel da pessoa na organização
 * @returns {UsageGuidance}
 */
export function usageGuidance(usage, role) {
  const { tone, lines } = usageSituation(usage, role);
  const offersPro = tone === 'warning' && usage.plan === 'FREE' && canContractPlan(role);
  return {
    tone,
    lines: offersPro
      ? [
          ...lines,
          `O plano PRO permite até ${PLANS.PRO.activeProjectLimit} projetos ativos. A contratação é feita em Plano e consumo.`,
        ]
      : lines,
  };
}

/**
 * Quanto do limite está em uso, desenhado. Os números estão sempre ao lado como texto: a barra os
 * repete e nunca é o único lugar onde eles estão.
 *
 * @param {Usage} usage
 * @returns {HTMLElement}
 */
export function usageMeter({ activeProjects: active, activeProjectLimit: limit, slotsLeft }) {
  const figure = `${active} de ${limit} projetos ativos`;
  return el('meter', {
    className: slotsLeft <= 0 ? 'nx-usage__meter nx-usage__meter--full' : 'nx-usage__meter',
    text: figure,
    attrs: {
      min: 0,
      max: limit,
      // Acima do limite a barra fica apenas cheia: os números ao lado dizem em quanto ele foi
      // passado.
      value: Math.min(active, limit),
      'aria-label': 'Projetos ativos em relação ao limite do plano',
      'aria-valuetext': figure,
    },
  });
}

/**
 * O que os números significam, desenhado; um aviso se destaca de uma situação comum.
 *
 * @param {UsageGuidance} guidance
 * @returns {HTMLElement}
 */
export function usageNote({ tone, lines }) {
  return el(
    'div',
    { className: tone === 'warning' ? 'nx-usage__note nx-usage__note--warning' : 'nx-usage__note' },
    lines.map((line) => el('p', { text: line })),
  );
}

/**
 * Cria o cartão de consumo de uma página.
 *
 * @param {object} context
 * @param {import('../api/organizations-api.js').MyOrganization} context.organization a organização
 *   na tela
 * @param {import('../api/organization-scope.js').OrganizationScope} context.scope o escopo por onde
 *   passa toda requisição da página
 * @param {import('./organization-page-host.js').OrganizationPageHost} context.page o que o cartão
 *   pede à página
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 *   `element` é o cartão; `open` o lê pela primeira vez, `refresh` o lê de novo, `cancel` descarta
 *   o que está em andamento
 */
export function createPlanUsage({ organization, scope, page }) {
  /** O título do cartão, com o plano ao lado assim que ele é conhecido. */
  const heading = (plan) =>
    el('div', { className: 'nx-section-header' }, [
      el('h2', {
        className: 'card-title mb-0',
        text: 'Uso do plano',
        attrs: { id: 'usage-title' },
      }),
      plan &&
        el('span', {
          className: `badge nx-badge nx-badge--${plan === 'PRO' ? 'pro' : 'primary'}`,
          text: `Plano ${plan}`,
        }),
    ]);

  /**
   * Os números, um medidor que os repete, o que fazer a respeito deles, e o caminho para o plano.
   *
   * @param {Usage} usage
   * @returns {Node[]}
   */
  function usageContent(usage) {
    return [
      heading(usage.plan),
      el('p', { className: 'nx-usage__figure' }, [
        el('strong', { className: 'nx-usage__count', text: String(usage.activeProjects) }),
        ` de ${usage.activeProjectLimit} projetos ativos`,
      ]),
      usageMeter(usage),
      usageNote(usageGuidance(usage, organization.role)),
      el('p', { className: 'nx-card-more' }, [
        el('a', { text: 'Ver plano e consumo', attrs: { href: planAddress(organization.id) } }),
      ]),
    ];
  }

  const region = createLoadedRegion({
    className: 'nx-usage nx-stack nx-stack--sm',
    loadingLabel: 'Carregando o uso do plano',
    unavailableText: 'O uso do plano não pôde ser lido agora.',
    read: (signal) => readUsage(scope, { signal }),
    accepts: isUsage,
    draw: usageContent,
    // O título do cartão está lá antes de o plano ser conhecido, e continua lá quando ele não pode
    // ser.
    frame: (state) => [heading(null), state],
    page,
  });
  return {
    ...region,
    element: el('section', { className: 'card', attrs: { 'aria-labelledby': 'usage-title' } }, [
      el('div', { className: 'card-body' }, [region.element]),
    ]),
  };
}
