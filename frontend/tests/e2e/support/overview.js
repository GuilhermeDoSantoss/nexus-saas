/**
 * Simulated backend answers for the overview of one organization: its numbers, the usage of its
 * plan and its latest events, with the shapes and the refusals of the contract
 * (openapi/nexus-api.yaml).
 *
 * What the role changes in the answer of the backend is done here too: the numbers of a role that
 * reads only its own projects say so (`ASSIGNED`), a leitor is not told how many members there
 * are, and the trail refuses everybody but a proprietário and an administrador. A page that asked
 * for what the role may not read would therefore fail its test instead of being served.
 */
import { SESSION, problem } from './backend.js';
import { ANA, UNNAMED } from './people.js';
import { ARCHIVE_ID, PORTAL_ID } from './workspace.js';

/** A fixed "now" for the events, so no assertion depends on the day of the run. */
const NOW = Date.parse('2027-01-20T12:00:00Z');
const hoursAgo = (hours) => new Date(NOW - hours * 60 * 60 * 1000).toISOString();

const ORGANIZATION_WIDE = ['OWNER', 'ADMIN'];

/**
 * The numbers of an organization at work, all different from one another, so that two of them
 * exchanged on the screen cannot pass.
 *
 * @param {string} role the role of the person reading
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

/** The numbers of an organization in which nothing was done yet. */
export function emptySummaryOf(role) {
  return {
    ...summaryOf(role),
    projects: { active: 0, archived: 0 },
    tasks: { todo: 0, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 },
    ...(role === 'VIEWER' ? {} : { activeMembers: 1 }),
  };
}

/** The usage of the FREE plan with slots left, the same number of projects as the summary. */
export const USAGE = {
  plan: 'FREE',
  activeProjectLimit: 5,
  activeProjects: 3,
  slotsLeft: 2,
  overLimit: false,
  asOf: hoursAgo(0),
};

/**
 * The latest events, newest first: the person's own act, somebody else's on an archived project, a
 * change of role, somebody without a name, and the team that operates the platform.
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
 * Answers the three readings of the overview of an organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, role: string }} organization the organization, with the person's role
 * @param {object} [answers] what replaces the default answer of each reading: a body, or what
 *   `route.fulfill` receives for a refusal (`problem`)
 * @param {object} [answers.summary]
 * @param {object} [answers.usage]
 * @param {object} [answers.audit]
 * @returns {Promise<{ summary: object, usage: object, audit: object, requests: string[] }>} the
 *   answers, which a test may replace while the page is open, and the readings that arrived, as
 *   path and query inside the organization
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
