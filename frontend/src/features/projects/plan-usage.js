/**
 * The usage of the plan of the organization on screen: how many active projects it has and how
 * many the plan in force allows.
 *
 * Part of the projects page (projects-page.js). Every role reads it (`GET /usage`), and nothing
 * in it is financial. What it must get right:
 *
 * - The numbers are the backend's, read when the page opens and again after every change that
 *   may have moved them (a project created or archived). Nothing is counted here.
 * - At the limit, the card says what frees a slot (archiving a project). Contracting belongs to
 *   the proprietário, so only a proprietário reads that the PRO plan allows more, together with
 *   the truth about it: it cannot be contracted in the interface yet.
 * - Above the limit (a PRO period that ended with more active projects than FREE allows), it
 *   says that nothing was deleted and when creations come back.
 * - The card is a courtesy next to the list. A failure to read it is shown in the card, with a
 *   way to try again, and never replaces the list; the one failure that is news about the whole
 *   page is handed to the page (organization-page-host.js).
 * - Like the lists (paged-list.js), it is out of the region of the page that announces its
 *   content: it is drawn again after every change, and a screen reader would read all of it each
 *   time. The change itself is announced by its own notice.
 */
import { errorState } from '../../shared/components/error-state.js';
import { isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { createLatestOnly, isCancellation } from '../../shared/utils/cancellation.js';
import { el, render } from '../../shared/utils/dom.js';
import { canContractPlan, canManageProject } from '../../shared/utils/permissions.js';
import { readUsage } from './projects-api.js';

/** @typedef {import('./projects-api.js').Usage} Usage */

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
 * Creates the usage card of the page.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization
 *   the organization on screen
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the card asks of the page
 * @returns {{ element: HTMLElement, open: () => void, refresh: () => void, cancel: () => void }}
 *   `element` is the card; `open` reads it for the first time, `refresh` reads it again, `cancel`
 *   drops what is in flight
 */
export function createPlanUsage({ organization, scope, page }) {
  // Able to receive focus by script only: where the focus rests when a redraw removes the
  // control that held it ("Tentar novamente").
  const body = el('div', {
    className: 'nx-usage nx-stack nx-stack--sm',
    attrs: { tabindex: '-1' },
  });
  const element = el(
    'section',
    { className: 'card', attrs: { 'aria-labelledby': 'usage-title', 'aria-live': 'off' } },
    [el('div', { className: 'card-body' }, [body])],
  );
  const latest = createLatestOnly();

  /**
   * Replaces the content of the card and keeps the focus in it when it was there.
   *
   * @param {...Node} nodes the new content
   */
  function draw(...nodes) {
    const heldFocus = body.contains(document.activeElement);
    render(body, ...nodes);
    if (heldFocus && !body.contains(document.activeElement)) {
      body.focus({ preventScroll: true });
    }
  }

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

  function showLoading() {
    draw(
      heading(null),
      el('div', { className: 'placeholder-glow', attrs: { role: 'status' } }, [
        el('span', { className: 'visually-hidden', text: 'Carregando o uso do plano' }),
        el('span', {
          className: 'placeholder nx-skeleton nx-skeleton--text',
          attrs: { 'aria-hidden': 'true' },
        }),
      ]),
    );
  }

  /** @param {Usage} usage */
  function showUsage(usage) {
    const guidance = usageGuidance(usage, organization.role);
    const figure = `${usage.activeProjects} de ${usage.activeProjectLimit} projetos ativos`;
    const full = usage.slotsLeft <= 0;
    draw(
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
    );
  }

  /** Reads the usage and draws it; a newer read replaces one that is on its way. */
  async function read() {
    try {
      const usage = await latest.run((signal) => readUsage(scope, { signal }));
      if (!isUsage(usage)) {
        throw new TypeError('The usage of the plan was answered without its numbers');
      }
      showUsage(usage);
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return;
      }
      // A session that ended is announced by the page as a whole; the card says nothing more.
      draw(
        heading(null),
        isAnnouncedSessionLoss(error)
          ? el('p', {
              className: 'nx-usage__note',
              text: 'O uso do plano não pôde ser lido agora.',
            })
          : errorState(error, {
              headingLevel: 3,
              onRetry: () => {
                showLoading();
                void read();
              },
            }),
      );
    }
  }

  return {
    element,
    open() {
      showLoading();
      void read();
    },
    refresh: () => void read(),
    cancel: () => latest.cancel(),
  };
}
