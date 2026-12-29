/**
 * The usage of the plan of the organization on screen: how many active projects it has and how
 * many the plan in force allows.
 *
 * A card of two pages, the projects of the organization and its overview, and the pieces it is
 * made of (the meter and what the situation means), which the page of the plan shows with more
 * room (features/plan). Every role reads the usage (`GET /usage`), and nothing in it is financial.
 * What it must get right:
 *
 * - The numbers are the backend's, read when the page opens and again after every change that
 *   may have moved them (a project created or archived). Nothing is counted here.
 * - At the limit, the card says what frees a slot (archiving a project). Contracting belongs to
 *   the proprietário, so only a proprietário reads that the PRO plan allows more, together with
 *   the truth about it: it cannot be contracted in the interface yet.
 * - Above the limit (a PRO period that ended with more active projects than FREE allows), it
 *   says that nothing was deleted and when creations come back.
 * - The card is a courtesy next to the rest of the page. A failure to read it is shown in the
 *   card and replaces nothing else (loaded-region.js); a change that moves the numbers is
 *   announced by its own notice, and not by the card.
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
 * @property {'neutral' | 'warning'} tone `warning` when no project can be created now
 * @property {string[]} lines what the numbers mean, one paragraph each
 */

/** "1 projeto ativo", "3 projetos ativos". */
const activeProjects = (count) => (count === 1 ? '1 projeto ativo' : `${count} projetos ativos`);

/**
 * What the numbers mean, for the situation of the plan and the person's role: how many slots are
 * left, or why there is none and what frees one.
 *
 * The wording per situation and per role is a business rule, the same wherever the usage is shown.
 *
 * @param {Usage} usage the usage as the API answered it
 * @param {unknown} role the person's role in the organization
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
 * What the card says under the numbers: the situation and, for a proprietário whose plan is full,
 * that the PRO plan allows more.
 *
 * @param {Usage} usage the usage as the API answered it
 * @param {unknown} role the person's role in the organization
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
          `O plano PRO permite até ${PLANS.PRO.activeProjectLimit} projetos ativos. A contratação pelo Nexus ainda não está disponível.`,
        ]
      : lines,
  };
}

/**
 * How much of the limit is in use, drawn. The numbers are always next to it as text: the bar
 * repeats them and is never the only place where they are.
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
      // Above the limit the bar is simply full: the numbers next to it say by how much.
      value: Math.min(active, limit),
      'aria-label': 'Projetos ativos em relação ao limite do plano',
      'aria-valuetext': figure,
    },
  });
}

/**
 * What the numbers mean, drawn; a warning stands out from an ordinary situation.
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
 * Creates the usage card of a page.
 *
 * @param {object} context
 * @param {import('../api/organizations-api.js').MyOrganization} context.organization
 *   the organization on screen
 * @param {import('../api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('./organization-page-host.js').OrganizationPageHost} context.page
 *   what the card asks of the page
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 *   `element` is the card; `open` reads it for the first time, `refresh` reads it again, `cancel`
 *   drops what is in flight
 */
export function createPlanUsage({ organization, scope, page }) {
  /** The title of the card, with the plan next to it once it is known. */
  const heading = (plan) =>
    el('div', { className: 'nx-section-header' }, [
      el('h2', {
        className: 'card-title mb-0',
        text: 'Uso do plano',
        attrs: { id: 'usage-title' },
      }),
      plan && el('span', { className: 'badge nx-badge nx-badge--primary', text: `Plano ${plan}` }),
    ]);

  /**
   * The numbers, a meter that repeats them, what to do about them, and the way to the plan.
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
      el('p', { className: 'nx-usage__more' }, [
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
    // The title of the card is there before the plan is known, and stays there when it cannot be.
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
