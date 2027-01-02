/**
 * Os números da organização: os projetos, as tarefas e as pessoas, e quanto do trabalho dos
 * projetos ativos já andou.
 *
 * O que precisa estar certo:
 *
 * - Todo número foi contado pelo backend, em uma resposta só. As únicas somas feitas aqui são de
 *   números dessa mesma resposta (as tarefas em aberto são as três situações abertas juntas).
 * - Ela diz o que os números cobrem. Um proprietário ou um administrador lê a organização inteira;
 *   os outros, os projetos de que participam, e "2 projetos ativos" não pode ser lido como o
 *   tamanho da organização. O título do cartão também diz isso, para quem percorre a página pelos
 *   títulos ou pelas regiões.
 * - As tarefas atrasadas fazem parte das pendentes, não se somam a elas, e o texto diz isso.
 * - O que o papel da pessoa não pode saber fica de fora. O número de membros, para um leitor, não é
 *   zero: não aparece.
 * - A proporção de cada situação é desenhada (share-bar.js), porque "quanto falta" é uma pergunta
 *   sobre a parte de um todo. O resto é número, e continua número.
 * - Antes do primeiro trabalho, zeros não dizem nada: o cartão dá lugar ao que fazer primeiro
 *   (first-steps.js) ou a quem pedir.
 */
import { CalendarClock, FolderKanban, ListTodo, UsersRound } from 'lucide';
import { emptyState } from '../../shared/components/empty-state.js';
import { createLoadedRegion } from '../../shared/components/loaded-region.js';
import { shareBar } from '../../shared/components/share-bar.js';
import { formatCount, statTiles } from '../../shared/components/stat-tiles.js';
import { membersAddress, projectsAddress } from '../../shared/utils/app-routes.js';
import { today } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { canListMembers, readsAllProjects } from '../../shared/utils/permissions.js';
import { TASK_STATUS_NAMES } from '../../shared/utils/task-statuses.js';
import { readSummary } from './dashboard-api.js';
import { firstSteps, firstStepsCard } from './first-steps.js';

/** @typedef {import('./dashboard-api.js').Summary} Summary */
/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */
/** @typedef {import('../../shared/components/stat-tiles.js').Tile} Tile */

/** Diz se um valor é uma contagem: um número inteiro, zero inclusive. */
const isCount = (value) => Number.isInteger(value) && /** @type {number} */ (value) >= 0;

/**
 * Diz se uma resposta tem todos os números que a página escreve. Uma a que falte algum é mostrada
 * como falha de leitura, nunca como um bloco com "undefined" dentro.
 *
 * Exportada para os testes.
 *
 * @param {unknown} answer o que a API respondeu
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
 * Os números mostrados primeiro, conforme o que a pessoa pode ler.
 *
 * Exportada para os testes: que números cada papel vê, e o que cada um diz cobrir, é a regra de
 * negócio deste cartão.
 *
 * @param {Summary} summary
 * @param {MyOrganization} organization a organização na tela, com o papel da pessoa nela
 * @returns {Tile[]}
 */
export function summaryTiles({ scope, projects, tasks, activeMembers }, organization) {
  const { overdue } = tasks;
  const archived =
    projects.archived > 0 &&
    `${formatCount(projects.archived)} ${projects.archived === 1 ? 'arquivado' : 'arquivados'}`;
  /** @type {Tile[]} */
  const tiles = [
    {
      label: 'Projetos ativos',
      iconNode: FolderKanban,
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
      iconNode: ListTodo,
      value: tasks.todo + tasks.inProgress + tasks.blocked,
      note: 'A fazer, em andamento ou bloqueadas',
    },
    {
      label: 'Tarefas atrasadas',
      iconNode: CalendarClock,
      value: overdue,
      note: overdue > 0 ? 'Pendentes com o prazo vencido' : 'Nenhum prazo vencido',
      attention: overdue > 0,
    },
  ];
  if (activeMembers !== null) {
    tiles.push({
      label: 'Membros ativos',
      iconNode: UsersRound,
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
 * O título dos números, que dá nome ao cartão.
 *
 * @param {boolean} coversAll se são da organização inteira, e não só dos projetos de que a pessoa
 *   participa
 * @param {string} className
 */
const numbersTitle = (coversAll, className) =>
  el('h2', {
    className,
    text: coversAll ? 'Números da organização' : 'Números dos seus projetos',
    attrs: { id: 'numbers-title' },
  });

/** O cartão dos números, a mesma região enquanto carregam, quando foram lidos e quando não. */
const numbersCard = (children) =>
  el(
    'section',
    { className: 'card nx-stats-card', attrs: { 'aria-labelledby': 'numbers-title' } },
    children,
  );

/**
 * Quanto do trabalho dos projetos ativos já andou.
 *
 * As tarefas canceladas ficam fora do todo: não estão feitas nem por fazer, e contá-las faria um
 * projeto concluído parecer inacabado. O cartão diz quantas ficaram de fora.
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
        ? ` ${formatCount(tasks.canceled)} tarefas canceladas ficam fora desta conta.`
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
              el('strong', { className: 'nx-progress__count', text: formatCount(tasks.done) }),
              ` de ${formatCount(total)} ${total === 1 ? 'tarefa concluída' : 'tarefas concluídas'}`,
            ]),
            // O que está feito preenche a barra a partir da esquerda. As outras situações seguem na
            // ordem em que duas vizinhas nunca têm cores que uma pessoa daltônica confunde.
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

/** O que se diz a quem não tem nenhum projeto e não pode criar um. */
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
 * Cria a região com os números da organização.
 *
 * @param {object} context
 * @param {MyOrganization} context.organization a organização na tela
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope o
 *   escopo por onde passa toda requisição da página
 * @param {import('../../shared/components/organization-page-host.js').OrganizationPageHost}
 *   context.page o que a região pede à página
 * @returns {import('../../shared/components/loaded-region.js').LoadedRegion}
 */
export function createWorkSummary({ organization, scope, page }) {
  return createLoadedRegion({
    className: 'nx-stack',
    loadingLabel: 'Carregando os números',
    unavailableText: 'Os números não puderam ser lidos agora.',
    // O dia é tomado quando os números são pedidos, então uma nova tentativa feita depois da
    // meia-noite pergunta pelo novo dia. A página não lê de novo sozinha.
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
          // Cada número diz o que é: o título é para quem percorre a página pelos títulos.
          numbersTitle(summary.scope === 'ORGANIZATION', 'visually-hidden'),
          statTiles(summaryTiles(summary, organization)),
        ]),
        progressCard(summary, organization),
      ];
    },
    // Sem os números, o cartão precisa dizer o que está sendo lido, ou o que não pôde ser. Sem
    // resposta ainda, é o papel que diz o que ele vai cobrir: o backend decide o alcance por ele.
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
