/**
 * Uma trilha de auditoria simulada de uma organização, e os nomes das pessoas dela.
 *
 * Ela responde como o contrato diz (openapi/nexus-api.yaml, docs/architecture/AUDIT.md): os eventos
 * mais novos primeiro, filtros exatos e somados, o começo do período incluído e o fim não, e um
 * cursor que só continua os filtros para os quais foi emitido. Um filtro com uma forma que o
 * contrato recusa recebe a recusa, e assim uma página que enviasse um reprovaria no teste em vez de
 * ser atendida.
 *
 * O que o papel muda também é feito aqui: a trilha recusa todos, menos um proprietário e um
 * administrador, e os nomes recusam um leitor.
 */
import { problem } from './backend.js';
import { ANA, BRUNO, CARLA, DAVI, ELISA, REMOVED, UNNAMED } from './people.js';
import { ARCHIVE_ID, PORTAL_ID } from './workspace.js';

/** A tarefa e o convite dos eventos. */
export const TASK_ID = 'e2000000-0000-4000-8000-00000000c3d4';
export const INVITATION_ID = 'c0a80101-0000-4000-8000-00000000e5f6';

const by = ({ identityId, displayName }) => ({
  kind: 'IDENTITY',
  identityId,
  currentDisplayName: displayName,
});

const OPERATOR = { kind: 'PLATFORM_OPERATOR', identityId: null, currentDisplayName: null };

const NOW = Date.parse('2027-01-20T15:00:00Z');

let sequence = 0;

/** Um evento, como a trilha o responde. */
export function auditEvent(hoursAgo, action, resourceType, resourceId, actor, roles = {}) {
  sequence += 1;
  return {
    id: `f3000000-0000-4000-8000-${String(sequence).padStart(12, '0')}`,
    occurredAt: new Date(NOW - hoursAgo * 60 * 60 * 1000).toISOString(),
    action,
    resourceType,
    resourceId,
    actor,
    previousRole: null,
    newRole: null,
    ...roles,
  };
}

/**
 * Eventos de todo tipo de item, os mais novos primeiro: os atos da pessoa, de outras, de alguém sem
 * nome, sobre alguém que saiu, e da equipe que opera a plataforma.
 *
 * @param {string} tenantId a organização
 * @returns {object[]}
 */
export function auditEvents(tenantId) {
  return [
    auditEvent(1, 'project.updated', 'project', PORTAL_ID, by(BRUNO)),
    auditEvent(3, 'task.completed', 'task', TASK_ID, by(DAVI)),
    auditEvent(
      5,
      'project.member_assigned',
      'project_member',
      `${PORTAL_ID}:${CARLA.identityId}`,
      by(ANA),
    ),
    auditEvent(26, 'membership.role_changed', 'membership', CARLA.identityId, by(BRUNO), {
      previousRole: 'MEMBER',
      newRole: 'MANAGER',
    }),
    auditEvent(27, 'invitation.created', 'invitation', INVITATION_ID, by(ANA)),
    auditEvent(50, 'membership.removed', 'membership', REMOVED.identityId, by(ANA)),
    auditEvent(75, 'project.archived', 'project', ARCHIVE_ID, by(UNNAMED)),
    auditEvent(200, 'organization.reactivated', 'organization', tenantId, OPERATOR),
    auditEvent(300, 'project.created', 'project', PORTAL_ID, by(BRUNO)),
    auditEvent(301, 'organization.provisioned', 'organization', tenantId, by(BRUNO)),
  ];
}

const UUID = '[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}';

/**
 * A forma que o contrato aceita de cada parâmetro. Qualquer outro parâmetro é um defeito da página.
 */
const PARAMETERS = {
  action: /^[a-z][a-z_]*(\.[a-z][a-z_]*)+$/,
  resourceType: /^[a-z][a-z_]*$/,
  resourceId: new RegExp(`^${UUID}(:${UUID})?$`),
  from: /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/,
  to: /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/,
  limit: /^([1-9]\d?|100)$/,
  cursor: /./,
};

/**
 * Inicia a trilha simulada de uma organização.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, role: string }} organization a organização, com o papel da pessoa
 * @param {{ events?: object[], people?: object[] }} [state] os eventos, os mais novos primeiro, e
 *   as pessoas da organização
 * @returns {Promise<{
 *   events: object[],
 *   people: object[],
 *   requests: string[],
 *   queries: () => Array<Record<string, string>>,
 *   refuseNext: (resource: 'audit' | 'collaborators', answer: object) => void,
 *   hold: (resource: 'audit' | 'collaborators') => { release: () => void },
 * }>} o estado, o que foi pedido (`requests` como caminho e consulta dentro da organização,
 *   `queries` os parâmetros de cada leitura da trilha), e duas formas de moldar a próxima resposta
 */
export async function simulateAudit(page, { id, role }, state = {}) {
  /** @type {Array<{ resource: string, answer?: object, wait?: Promise<void> }>} */
  const overrides = [];
  const trail = {
    events: state.events ?? auditEvents(id),
    people: state.people ?? [ANA, BRUNO, CARLA, DAVI, ELISA, UNNAMED],
    /** @type {string[]} */
    requests: [],
    queries: () =>
      trail.requests
        .filter((request) => request.startsWith('audit'))
        .map((request) => Object.fromEntries(new URLSearchParams(request.slice(5)))),
    refuseNext: (resource, answer) => void overrides.push({ resource, answer }),
    hold(resource) {
      let release = () => {};
      const wait = new Promise((resolve) => {
        release = () => resolve(undefined);
      });
      overrides.push({ resource, wait });
      return { release };
    },
  };

  /** A página da trilha para uma consulta, ou a recusa dela. */
  function audit(query) {
    if (!['OWNER', 'ADMIN'].includes(role)) {
      return problem(403, 'authorization.permission_denied');
    }
    for (const [name, value] of query) {
      if (!PARAMETERS[name]) {
        throw new Error(`The trail has no parameter "${name}"`);
      }
      if (!PARAMETERS[name].test(value)) {
        return problem(400, 'audit.invalid_filter');
      }
    }
    const { from, to, cursor, limit = '50', ...exact } = Object.fromEntries(query);
    if (from && to && Date.parse(from) >= Date.parse(to)) {
      return problem(400, 'audit.invalid_filter');
    }
    const issuedFor = JSON.stringify([exact, from, to]);
    const position = cursor ? JSON.parse(atob(cursor)) : { start: 0, issuedFor };
    if (position.issuedFor !== issuedFor) {
      return problem(400, 'audit.invalid_cursor');
    }
    const found = trail.events.filter(
      (event) =>
        Object.entries(exact).every(([name, value]) => event[name] === value) &&
        (!from || Date.parse(event.occurredAt) >= Date.parse(from)) &&
        (!to || Date.parse(event.occurredAt) < Date.parse(to)),
    );
    const end = position.start + Number(limit);
    return {
      json: {
        items: found.slice(position.start, end),
        nextCursor: end < found.length ? btoa(JSON.stringify({ start: end, issuedFor })) : null,
      },
    };
  }

  const answers = {
    audit,
    collaborators: () =>
      role === 'VIEWER'
        ? problem(403, 'authorization.permission_denied')
        : {
            json: {
              items: trail.people.map(({ identityId, displayName }) => ({
                identityId,
                displayName,
              })),
              nextCursor: null,
            },
          },
  };

  await page.route(`**/app/api/v1/organizations/${id}/*`, async (route) => {
    const url = new URL(route.request().url());
    const resource = url.pathname.split('/').at(-1);
    trail.requests.push(`${resource}${url.search}`);
    if (!answers[resource] || route.request().method() !== 'GET') {
      throw new Error(`The audit page asked for ${route.request().method()} ${resource}`);
    }
    const next = overrides.findIndex((override) => override.resource === resource);
    const [override] = next === -1 ? [] : overrides.splice(next, 1);
    // Julgado quando chega, como o backend faz: o que fica retido é a resposta, não a pergunta.
    const answer = override?.answer ?? answers[resource](url.searchParams);
    await override?.wait;
    // Uma requisição de que a página desistiu não tem mais a quem responder.
    await route.fulfill(answer).catch(() => {});
  });
  return trail;
}
