/**
 * The usage of the plan of the organization on screen: how many active projects it has and how
 * many the plan in force allows.
 *
 * A card of two pages, the projects of the organization and its overview. Every role reads it
 * (`GET /usage`), and nothing in it is financial. What it must get right:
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
import { readUsage } from '../api/plan-usage-api.js';
import { el } from '../utils/dom.js';
import { canContractPlan, canManageProject } from '../utils/permissions.js';
import { createLoadedRegion } from './loaded-region.js';

/** @typedef {import('../api/plan-usage-api.js').Usage} Usage */

/** How many active projects the PRO plan allows, as the catalog of plans defines it. */
const PRO_ACTIVE_PROJECT_LIMIT = 50;

/** "1 projeto ativo", "3 projetos ativos". */
const activeProjects = (count) => (count === 1 ? '1 projeto ativo' : `${count} projetos ativos`);

/**
 * What the card says under the numbers, for the situation of the plan and the person's role.
 *
 * Exported for its tests: the wording per situation and per role is the business rule of this
 * card.
 *
 * @param {Usage} usage the usage as the API answered it
 * @param {unknown} role the person's role in the organization
 * @returns {{ tone: 'neutral' | 'warning', lines: string[] }}
 */
export function usageGuidance(usage, role) {
  const manages = canManageProject(role);
  const upgrade =
    usage.plan === 'FREE' && canContractPlan(role)
      ? `O plano PRO permite até ${PRO_ACTIVE_PROJECT_LIMIT} projetos ativos. A contratação pelo Nexus ainda não está disponível.`
      : null;
  if (usage.overLimit) {
    return {
      tone: 'warning',
      lines: [
        `Esta organização está acima do limite do plano: ${activeProjects(usage.activeProjects)} para um limite de ${usage.activeProjectLimit}. Nada foi apagado, e os projetos existentes continuam funcionando.`,
        manages
          ? 'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite: arquive os que não estão mais em uso.'
          : 'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite.',
        upgrade,
      ].filter((line) => line !== null),
    };
  }
  if (usage.slotsLeft <= 0) {
    return {
      tone: 'warning',
      lines: [
        manages
          ? 'O limite de projetos ativos do plano foi atingido. Para criar outro, arquive um projeto que não esteja mais em uso: o arquivamento libera a vaga.'
          : 'O limite de projetos ativos do plano foi atingido. Arquivar um projeto libera a vaga para um novo.',
        upgrade,
      ].filter((line) => line !== null),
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
 * Whether an answer has the numbers the card writes. Anything else is not drawn: a card with
 * "undefined de undefined" would be worse than a card that says it could not be read.
 *
 * @param {unknown} usage what the API answered
 * @returns {usage is Usage}
 */
function isUsage(usage) {
  const {
    plan,
    activeProjectLimit,
    activeProjects: active,
    slotsLeft,
  } = /** @type {Record<string, unknown>} */ (usage ?? {});
  return (
    (plan === 'FREE' || plan === 'PRO') &&
    Number.isInteger(activeProjectLimit) &&
    Number.isInteger(active) &&
    Number.isInteger(slotsLeft)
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
   * The numbers, a meter that repeats them and what to do about them.
   *
   * @param {Usage} usage
   * @returns {Node[]}
   */
  function usageContent(usage) {
    const guidance = usageGuidance(usage, organization.role);
    const figure = `${usage.activeProjects} de ${usage.activeProjectLimit} projetos ativos`;
    const full = usage.slotsLeft <= 0;
    return [
      heading(usage.plan),
      el('p', { className: 'nx-usage__figure' }, [
        el('strong', { className: 'nx-usage__count', text: String(usage.activeProjects) }),
        ` de ${usage.activeProjectLimit} projetos ativos`,
      ]),
      el('meter', {
        className: full ? 'nx-usage__meter nx-usage__meter--full' : 'nx-usage__meter',
        text: figure,
        attrs: {
          min: 0,
          max: usage.activeProjectLimit,
          // Above the limit the bar is simply full: the numbers next to it say by how much.
          value: Math.min(usage.activeProjects, usage.activeProjectLimit),
          'aria-label': 'Projetos ativos em relação ao limite do plano',
          'aria-valuetext': figure,
        },
      }),
      el(
        'div',
        {
          className:
            guidance.tone === 'warning'
              ? 'nx-usage__note nx-usage__note--warning'
              : 'nx-usage__note',
        },
        guidance.lines.map((line) => el('p', { text: line })),
      ),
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
