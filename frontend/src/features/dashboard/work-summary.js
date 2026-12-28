/**
 * The numbers of the organization: the projects, the tasks and the people, and how far the work
 * of the active projects has gone.
 *
 * What it must get right:
 *
 * - Every number is one the backend counted, in one answer. The only sums made here are of
 *   numbers of that same answer (the open tasks are the three open states together).
 * - It says what the numbers cover. A proprietário or an administrador reads the whole
 *   organization; the others, the projects they participate in, and "2 projetos ativos" must not
 *   be read as the size of the organization. The title of the card says it too, for whoever walks
 *   the page by its headings or regions.
 * - Late tasks are part of the pending ones, not an addition to them, and the text says so.
 * - What the person's role may not know is left out. The number of members of a leitor is not
 *   zero: it is not there.
 * - The proportion of each state is drawn (share-bar.js), because "how far are we" is a question
 *   about a part of a whole. Everything else is a number, and stays a number.
 * - Before the first work, zeros say nothing: the card gives its place to what to do first
 *   (first-steps.js) or to who to ask.
 */
import { FolderKanban, TriangleAlert } from 'lucide';
import { emptyState } from '../../shared/components/empty-state.js';
import { icon } from '../../shared/components/icon.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { shareBar } from '../../shared/components/share-bar.js';
import { membersAddress, projectsAddress } from '../../shared/utils/app-routes.js';
import { today } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { canListMembers, readsAllProjects } from '../../shared/utils/permissions.js';
import { TASK_STATUS_NAMES } from '../../shared/utils/task-statuses.js';
import { readSummary } from './dashboard-api.js';
import { firstSteps, firstStepsCard } from './first-steps.js';

/** @typedef {import('./dashboard-api.js').Summary} Summary */
/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */

/** A number as the person writes it: "1.250". */
const formatted = (count) => count.toLocaleString('pt-BR');

/** Whether a value is a count: a whole number, zero included. */
const isCount = (value) => Number.isInteger(value) && /** @type {number} */ (value) >= 0;

/**
 * Whether an answer has every number the page writes. An answer without one of them is shown as a
 * failure to read, never as a tile with "undefined" in it.
 *
 * Exported for its tests.
 *
 * @param {unknown} answer what the API answered
 * @returns {answer is Summary}
 */
export function isSummary(answer) {
  const { scope, projects, tasks, activeMembers } = /** @type {Record<string, any>} */ (
    answer ?? {}
  );
  return (
    (scope === 'ORGANIZATION' || scope === 'ASSIGNED') &&
    [projects?.active, projects?.archived].every(isCount) &&
    [
      tasks?.todo,
      tasks?.inProgress,
      tasks?.blocked,
      tasks?.done,
      tasks?.canceled,
      tasks?.overdue,
    ].every(isCount) &&
    (activeMembers === null || isCount(activeMembers))
  );
}

/**
 * @typedef {object} Tile
 * @property {string} label what is counted
 * @property {number} value the number
 * @property {string} note what the number covers, or what it means
 * @property {boolean} [attention] true for a number that asks for action: it is drawn with a
 *   warning sign, and its note says what the matter is
 * @property {{ label: string, href: string }} [link] where the items counted are
 */

/**
 * The numbers shown first, for what the person may read.
 *
 * Exported for its tests: which numbers a role sees and what each one says it covers is the
 * business rule of this card.
 *
 * @param {Summary} summary
 * @param {MyOrganization} organization the organization on screen, with the person's role in it
 * @returns {Tile[]}
 */
export function summaryTiles({ scope, projects, tasks, activeMembers }, organization) {
  const { overdue } = tasks;
  const archived =
    projects.archived > 0 &&
    `${formatted(projects.archived)} ${projects.archived === 1 ? 'arquivado' : 'arquivados'}`;
  /** @type {Tile[]} */
  const tiles = [
    {
      label: 'Projetos ativos',
      value: projects.active,
      note:
        scope === 'ASSIGNED'
          ? archived
            ? `De que você participa, mais ${archived}`
            : 'De que você participa'
          : archived
            ? `Mais ${archived}`
            : 'Nenhum arquivado',
      link: { label: 'Ver projetos', href: projectsAddress(organization.id) },
    },
    {
      label: 'Tarefas pendentes',
      value: tasks.todo + tasks.inProgress + tasks.blocked,
      note: 'A fazer, em andamento ou bloqueadas',
    },
    {
      label: 'Tarefas atrasadas',
      value: overdue,
      note: overdue > 0 ? 'Pendentes com o prazo vencido' : 'Nenhum prazo vencido',
      attention: overdue > 0,
    },
  ];
  if (activeMembers !== null) {
    tiles.push({
      label: 'Membros ativos',
      value: activeMembers,
      note: 'Na organização',
      link: canListMembers(organization.role)
        ? { label: 'Ver membros', href: membersAddress(organization.id) }
        : undefined,
    });
  }
  return tiles;
}

/**
 * The title of the numbers, which names their card.
 *
 * @param {boolean} coversAll whether they are of the whole organization, and not only of the
 *   projects the person participates in
 * @param {string} className
 */
const numbersTitle = (coversAll, className) =>
  el('h2', {
    className,
    text: coversAll ? 'Números da organização' : 'Números dos seus projetos',
    attrs: { id: 'numbers-title' },
  });

/** The card of the numbers, the same region while they load, when they are read and when not. */
const numbersCard = (children) =>
  el(
    'section',
    { className: 'card nx-stats-card', attrs: { 'aria-labelledby': 'numbers-title' } },
    children,
  );

/** One number of the summary. */
function tileElement({ label, value, note, attention, link }) {
  return el(
    'div',
    { className: `nx-stats__item${attention ? ' nx-stats__item--attention' : ''}` },
    [
      el('dt', { className: 'nx-stats__label', text: label }),
      el('dd', { className: 'nx-stats__value' }, [
        attention && icon(TriangleAlert, { className: 'nx-stats__sign' }),
        formatted(value),
      ]),
      el('dd', { className: 'nx-stats__note', text: note }),
      link &&
        el('dd', { className: 'nx-stats__more' }, [
          el('a', { text: link.label, attrs: { href: link.href } }),
        ]),
    ],
  );
}

/**
 * How far the work of the active projects has gone.
 *
 * Cancelled tasks are outside the whole: they are neither done nor to be done, and counting them
 * would make a finished project look unfinished. The card says how many were left out.
 *
 * @param {Summary} summary
 * @param {MyOrganization} organization
 * @returns {HTMLElement}
 */
function progressCard({ scope, tasks }, organization) {
  const total = tasks.todo + tasks.inProgress + tasks.blocked + tasks.done;
  const covered =
    scope === 'ORGANIZATION'
      ? 'Tarefas dos projetos ativos da organização.'
      : 'Tarefas dos projetos ativos de que você participa.';
  const leftOut =
    tasks.canceled === 1
      ? ' 1 tarefa cancelada fica fora desta conta.'
      : tasks.canceled > 1
        ? ` ${formatted(tasks.canceled)} tarefas canceladas ficam fora desta conta.`
        : '';
  return el('section', { className: 'card', attrs: { 'aria-labelledby': 'progress-title' } }, [
    el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
      el('h2', {
        className: 'card-title mb-0',
        text: 'Andamento das tarefas',
        attrs: { id: 'progress-title' },
      }),
      ...(total === 0
        ? [
            el('p', { className: 'mb-0' }, [
              'Nenhuma tarefa para acompanhar nos projetos ativos. ',
              el('a', {
                text: 'Abrir projetos',
                attrs: { href: projectsAddress(organization.id) },
              }),
            ]),
          ]
        : [
            el('p', { className: 'nx-progress__figure' }, [
              el('strong', { className: 'nx-progress__count', text: formatted(tasks.done) }),
              ` de ${formatted(total)} ${total === 1 ? 'tarefa concluída' : 'tarefas concluídas'}`,
            ]),
            // What is done fills the bar from the left. The other states follow in the order in
            // which no two neighbours are colors a person with color blindness confuses.
            ...shareBar([
              { label: TASK_STATUS_NAMES.DONE.plural, value: tasks.done, tone: 'done' },
              { label: TASK_STATUS_NAMES.BLOCKED.plural, value: tasks.blocked, tone: 'blocked' },
              {
                label: TASK_STATUS_NAMES.IN_PROGRESS.plural,
                value: tasks.inProgress,
                tone: 'progress',
              },
              { label: TASK_STATUS_NAMES.TODO.plural, value: tasks.todo, tone: 'waiting' },
            ]),
          ]),
      el('p', { className: 'nx-progress__note', text: `${covered}${leftOut}` }),
    ]),
  ]);
}

/** What somebody without any project, and who cannot create one, is told. */
function noProjectCard() {
  return el('div', { className: 'card' }, [
    el('div', { className: 'card-body' }, [
      emptyState({
        iconNode: FolderKanban,
        title: 'Você ainda não participa de nenhum projeto',
        description:
          'Quando quem conduz um projeto adicionar você como participante, o andamento do trabalho aparece aqui.',
        headingLevel: 2,
      }),
    ]),
  ]);
}

/**
 * Creates the region with the numbers of the organization.
 *
 * @param {object} context
 * @param {MyOrganization} context.organization the organization on screen
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost} context.page
 *   what the region asks of the page
 * @returns {import('../../shared/components/loaded-region.js').LoadedRegion}
 */
export function createWorkSummary({ organization, scope, page }) {
  return createLoadedRegion({
    className: 'nx-stack',
    loadingLabel: 'Carregando os números',
    unavailableText: 'Os números não puderam ser lidos agora.',
    // The day is taken when the numbers are asked for, so a new attempt made after midnight asks
    // about the new day. The page does not read again by itself.
    read: (signal) => readSummary(scope, { today: today(), signal }),
    accepts: isSummary,
    draw(/** @type {Summary} */ summary) {
      const steps = firstSteps(summary, organization);
      if (steps) {
        return [firstStepsCard(steps)];
      }
      if (summary.projects.active === 0 && summary.projects.archived === 0) {
        return [noProjectCard()];
      }
      return [
        numbersCard([
          // Each number says what it is: the title is for whoever walks the page by its headings.
          numbersTitle(summary.scope === 'ORGANIZATION', 'visually-hidden'),
          el('dl', { className: 'nx-stats' }, summaryTiles(summary, organization).map(tileElement)),
        ]),
        progressCard(summary, organization),
      ];
    },
    // Without its numbers the card has to say what is being read, or what could not be. With no
    // answer yet, the role tells what it will cover: the backend decides the scope by it.
    frame: (state) => [
      numbersCard([
        el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
          numbersTitle(readsAllProjects(organization.role), 'card-title mb-0'),
          state,
        ]),
      ]),
    ],
    page,
  });
}
