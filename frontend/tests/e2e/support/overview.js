/**
 * Respostas simuladas do backend para a visão geral de uma organização: os números dela, o consumo
 * do plano e os eventos mais recentes, com as formas e as recusas do contrato
 * (openapi/nexus-api.yaml).
 *
 * O que o papel muda na resposta do backend também é feito aqui: os números de um papel que só lê
 * os próprios projetos dizem isso (`ASSIGNED`), um leitor não é informado de quantos membros há, e
 * a trilha recusa todos, menos um proprietário e um administrador. Por isso uma página que pedisse
 * o que o papel não pode ler reprovaria no teste em vez de ser atendida.
 */
import { SESSION, problem } from './backend.js';
import { ANA, UNNAMED } from './people.js';
import { ARCHIVE_ID, PORTAL_ID } from './workspace.js';

/** Um "agora" fixo para os eventos, para nenhuma asserção depender do dia da execução. */
const NOW = Date.parse('2027-01-20T12:00:00Z');
const hoursAgo = (hours) => new Date(NOW - hours * 60 * 60 * 1000).toISOString();

const ORGANIZATION_WIDE = ['OWNER', 'ADMIN'];

/**
 * Os números de uma organização em atividade, todos diferentes entre si, para que dois deles
 * trocados na tela não possam passar.
 *
 * @param {string} role o papel de quem lê
 * @returns {object}
 */
export function summaryOf(role) {
  return {
    scope: ORGANIZATION_WIDE.includes(role) ? 'ORGANIZATION' : 'ASSIGNED',
    projects: { active: 3, archived: 1 },
    tasks: { todo: 7, inProgress: 4, blocked: 2, done: 15, canceled: 5, overdue: 6 },
    activeMembers: role === 'VIEWER' ? null : 9,
  };
}

/** Os números de uma organização em que ainda não se fez nada. */
export function emptySummaryOf(role) {
  return {
    ...summaryOf(role),
    projects: { active: 0, archived: 0 },
    tasks: { todo: 0, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 },
    ...(role === 'VIEWER' ? {} : { activeMembers: 1 }),
  };
}

/** O consumo do plano FREE com vagas sobrando, com o mesmo número de projetos do resumo. */
export const USAGE = {
  plan: 'FREE',
  activeProjectLimit: 5,
  activeProjects: 3,
  slotsLeft: 2,
  overLimit: false,
  asOf: hoursAgo(0),
};

/**
 * Os eventos mais recentes, os mais novos primeiro: um ato da própria pessoa, um de outra em um
 * projeto arquivado, uma troca de papel, alguém sem nome, e a equipe que opera a plataforma.
 *
 * @returns {object[]}
 */
export function latestEvents() {
  const event = (number, hours, action, resourceType, resourceId, actor, roles = {}) => ({
    id: `f3000000-0000-4000-8000-00000000000${number}`,
    occurredAt: hoursAgo(hours),
    action,
    resourceType,
    resourceId,
    actor,
    previousRole: null,
    newRole: null,
    ...roles,
  });
  const by = ({ identityId, displayName }) => ({
    kind: 'IDENTITY',
    identityId,
    currentDisplayName: displayName,
  });
  return [
    event(1, 1, 'project.created', 'project', PORTAL_ID, by(SESSION)),
    event(2, 5, 'project.archived', 'project', ARCHIVE_ID, by(ANA)),
    event(3, 26, 'membership.role_changed', 'membership', UNNAMED.identityId, by(ANA), {
      previousRole: 'MEMBER',
      newRole: 'MANAGER',
    }),
    event(4, 50, 'task.completed', 'task', 'e2000000-0000-4000-8000-000000000001', by(UNNAMED)),
    event(5, 400, 'organization.reactivated', 'organization', PORTAL_ID, {
      kind: 'PLATFORM_OPERATOR',
      identityId: null,
      currentDisplayName: null,
    }),
  ];
}

/**
 * Responde as três leituras da visão geral de uma organização.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, role: string }} organization a organização, com o papel da pessoa
 * @param {object} [answers] o que substitui a resposta padrão de cada leitura: um corpo, ou o que
 *   `route.fulfill` recebe para uma recusa (`problem`)
 * @param {object} [answers.summary]
 * @param {object} [answers.usage]
 * @param {object} [answers.audit]
 * @returns {Promise<{ summary: object, usage: object, audit: object, requests: string[] }>} as
 *   respostas, que um teste pode trocar enquanto a página está aberta, e as leituras que chegaram,
 *   como caminho e consulta dentro da organização
 */
export async function simulateOverview(page, { id, role }, answers = {}) {
  const overview = {
    summary: summaryOf(role),
    usage: USAGE,
    audit: ORGANIZATION_WIDE.includes(role)
      ? { items: latestEvents(), nextCursor: null }
      : problem(403, 'authorization.permission_denied'),
    ...answers,
    /** @type {string[]} */
    requests: [],
  };
  await page.route(`**/app/api/v1/organizations/${id}/*`, (route) => {
    const url = new URL(route.request().url());
    const resource = url.pathname.split('/').at(-1);
    if (!['summary', 'usage', 'audit'].includes(resource)) {
      return route.fallback();
    }
    overview.requests.push(`${resource}${url.search}`);
    const answer = overview[resource];
    return route.fulfill(typeof answer.status === 'number' ? answer : { json: answer });
  });
  return overview;
}
