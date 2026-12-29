/**
 * A simulated audit trail of one organization, and the names of its people.
 *
 * It answers as the contract says (openapi/nexus-api.yaml, docs/architecture/AUDIT.md): newest
 * first, filters exact and combined, the start of the period included and its end not, and a
 * cursor that only continues the filters it was issued for. A filter with a shape the contract
 * refuses gets the refusal, so a page that sent one would fail its test instead of being served.
 *
 * What the role changes is done here too: the trail refuses everybody but a proprietário and an
 * administrador, and the names refuse a leitor.
 */
import { problem } from './backend.js';
import { ANA, BRUNO, CARLA, DAVI, ELISA, REMOVED, UNNAMED } from './people.js';
import { ARCHIVE_ID, PORTAL_ID } from './workspace.js';

/** The task and the invitation of the events. */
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

/** One event, as the trail answers it. */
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
 * Events of every type of item, newest first: the acts of the person, of others, of somebody
 * without a name, on somebody who left, and of the team that operates the platform.
 *
 * @param {string} tenantId the organization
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

/** The form the contract takes of each parameter. Any other parameter is a defect of the page. */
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
 * Starts the simulated trail of an organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, role: string }} organization the organization, with the person's role
 * @param {{ events?: object[], people?: object[] }} [state] the events, newest first, and the
 *   people of the organization
 * @returns {Promise<{
 *   events: object[],
 *   people: object[],
 *   requests: string[],
 *   queries: () => Array<Record<string, string>>,
 *   refuseNext: (resource: 'audit' | 'collaborators', answer: object) => void,
 *   hold: (resource: 'audit' | 'collaborators') => { release: () => void },
 * }>} the state, what was asked (`requests` as path and query inside the organization, `queries`
 *   the parameters of each reading of the trail), and two ways to shape the next answer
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

  /** The page of the trail for a query, or its refusal. */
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
    // Judged when it arrives, as the backend does: what is held is the answer, not the question.
    const answer = override?.answer ?? answers[resource](url.searchParams);
    await override?.wait;
    // A request the page gave up on has nobody left to answer.
    await route.fulfill(answer).catch(() => {});
  });
  return trail;
}
