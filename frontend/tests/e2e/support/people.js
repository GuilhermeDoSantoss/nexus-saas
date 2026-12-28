/**
 * A simulated backend for the members and the invitations of one organization.
 *
 * Unlike the single answers of backend.js, this one keeps state: a test removes a member and the
 * next read of the list no longer has it, which is what the screen relies on after every change.
 * The routes, the bodies and the status codes are the ones of the contract
 * (openapi/nexus-api.yaml); nothing here exists that the backend does not answer.
 *
 * Two things the backend does to the data are done here as well, because the screen shows them:
 *
 * - an invited address is stored, and answered, without the spaces around it and in lower case
 *   (docs/architecture/INVITATIONS.md);
 * - a member who loses the authority to invite has the pending invitations they issued revoked in
 *   the same change: all of them on a removal or a role below administrador, the ones for the
 *   role of proprietário when a proprietário becomes administrador (the same document, on the
 *   loss of authority). Without this a test could not tell "both lists were read again" from
 *   "both requests were sent".
 *
 * It decides nothing about permissions. A test that needs a refusal says so with `refuseNext`,
 * with the code the backend would use.
 */
import { AURORA, INVITATION_TOKEN, SESSION } from './backend.js';

const DAY = 24 * 60 * 60 * 1000;

/** A fixed "now" for the dates of the fixtures, so no assertion depends on the day of the run. */
const NOW = Date.parse('2027-01-20T12:00:00Z');

const at = (days) => new Date(NOW + days * DAY).toISOString();

/** Synthetic people; the first is the signed-in person of the tests. */
export const BRUNO = { identityId: SESSION.identityId, displayName: SESSION.displayName };
export const ANA = { identityId: '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60', displayName: 'Ana Souza' };
export const CARLA = {
  identityId: '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71',
  displayName: 'Carla Mendes',
};
export const DAVI = {
  identityId: '7c3f2e40-9d5f-4eac-9081-3f4e5d6c7b82',
  displayName: 'Davi Rocha',
};
export const ELISA = {
  identityId: '8d403f51-ae60-4fbd-a192-405f6e7d8c93',
  displayName: 'Elisa Prado',
};
/** Somebody who never signed in with a name. */
export const UNNAMED = { identityId: '9e514062-bf71-40ce-b2a3-51607f8e9da4', displayName: null };
/**
 * Somebody who was removed. The application answers names only for whoever participates in the
 * organization at that moment, so a removed member never has one (MEMBER_ADMINISTRATION.md).
 */
export const REMOVED = { identityId: 'af625173-c082-41df-83b4-6271809fae05', displayName: null };

/**
 * The members of the organization of the tests, as the administrative list answers them.
 *
 * @param {string} [actorRole] the role of the signed-in person in the organization
 * @returns {object[]}
 */
export function members(actorRole = AURORA.role) {
  const member = (person, role, joined, revoked = null) => ({
    ...person,
    role,
    status: revoked === null ? 'ACTIVE' : 'REVOKED',
    joinedAt: at(joined),
    revokedAt: revoked === null ? null : at(revoked),
  });
  return [
    member(BRUNO, actorRole, -40),
    member(ANA, 'ADMIN', -35),
    member(CARLA, 'MANAGER', -30),
    member(DAVI, 'MEMBER', -20),
    member(ELISA, 'VIEWER', -10),
    member(UNNAMED, 'MEMBER', -5),
    member(REMOVED, 'MEMBER', -38, -3),
  ];
}

/** The invitations of the organization of the tests, newest first, one in each status. */
export function invitations() {
  const invitation = (suffix, email, role, status, invitedBy, created) => ({
    id: `c0a80101-0000-4000-8000-0000000000${suffix}`,
    email,
    role,
    status,
    invitedBy: invitedBy.identityId,
    createdAt: at(created),
    expiresAt: at(created + 7),
  });
  return [
    invitation('01', 'gabriela.nunes@example.com', 'MEMBER', 'PENDING', BRUNO, -1),
    invitation('02', 'heitor.alves@example.com', 'OWNER', 'PENDING', ANA, -2),
    invitation('03', 'iris.campos@example.com', 'MANAGER', 'ACCEPTED', BRUNO, -6),
    invitation('04', 'joao.pires@example.com', 'VIEWER', 'REVOKED', ANA, -8),
    invitation('05', 'karina.dias@example.com', 'MEMBER', 'EXPIRED', BRUNO, -15),
  ];
}

/**
 * Starts the simulated members and invitations of an organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId the organization of the routes
 * @param {object} [state]
 * @param {object[]} [state.members] the members, active and removed
 * @param {object[]} [state.invitations] the invitations, newest first
 * @returns {Promise<{
 *   members: object[],
 *   invitations: object[],
 *   requests: Array<{ method: string, resource: string, body: unknown, csrf: string | null }>,
 *   changes: () => Array<{ method: string, resource: string, body: unknown, csrf: string | null }>,
 *   refuseNext: (method: string, resource: string | RegExp, answer: object) => void,
 *   hold: (method: string, resource: string | RegExp) => { release: () => void },
 * }>} the state, everything that was asked, and two ways to shape the next answer: a refusal, or
 *   an answer that waits until the test releases it
 */
export async function simulatePeople(page, tenantId, state = {}) {
  const people = {
    members: state.members ?? members(),
    invitations: state.invitations ?? invitations(),
    requests: [],
    changes: () => people.requests.filter(({ method }) => method !== 'GET'),
    refuseNext(method, resource, answer) {
      overrides.push({ method, resource, answer });
    },
    hold(method, resource) {
      let release;
      const released = new Promise((resolve) => {
        release = resolve;
      });
      overrides.push({ method, resource, wait: released });
      return { release };
    },
  };
  /** @type {Array<{ method: string, resource: string | RegExp, answer?: object, wait?: Promise<void> }>} */
  const overrides = [];
  const base = `/app/api/v1/organizations/${tenantId}`;

  /** Revokes the pending invitations a member issued, as the backend does in the same change. */
  function revokeInvitationsOf(identityId, onlyRole = null) {
    for (const invitation of people.invitations) {
      if (
        invitation.invitedBy === identityId &&
        invitation.status === 'PENDING' &&
        (onlyRole === null || invitation.role === onlyRole)
      ) {
        invitation.status = 'REVOKED';
      }
    }
  }

  /** One page of a list, with an opaque cursor that is the index of its first item. */
  function pageOf(items, url) {
    const limit = Number(url.searchParams.get('limit') ?? 50);
    const start = Number((url.searchParams.get('cursor') ?? 'c0').slice(1));
    const end = start + limit;
    return {
      json: { items: items.slice(start, end), nextCursor: end < items.length ? `c${end}` : null },
    };
  }

  /** The answer of the contract for a request, changing the state as the backend would. */
  function answer(method, resource, url, body) {
    if (method === 'GET' && resource === '/members') {
      const status = url.searchParams.get('status') ?? 'ACTIVE';
      return pageOf(
        people.members.filter((member) => member.status === status),
        url,
      );
    }
    if (method === 'GET' && resource === '/invitations') {
      return pageOf(people.invitations, url);
    }
    const member = resource.match(/^\/members\/([^/]+)$/);
    if (member) {
      const found = people.members.find(({ identityId }) => identityId === member[1]);
      if (method === 'PATCH') {
        const from = found.role;
        found.role = body.role;
        if (!['OWNER', 'ADMIN'].includes(found.role)) {
          revokeInvitationsOf(found.identityId);
        } else if (from === 'OWNER' && found.role === 'ADMIN') {
          revokeInvitationsOf(found.identityId, 'OWNER');
        }
        return { json: { identityId: found.identityId, role: found.role } };
      }
      if (method === 'DELETE') {
        found.status = 'REVOKED';
        found.revokedAt = at(0);
        // From here on the application no longer answers this person's name.
        found.displayName = null;
        revokeInvitationsOf(found.identityId);
        return { status: 204 };
      }
    }
    if (method === 'POST' && resource === '/invitations') {
      const created = {
        id: 'c0a80101-0000-4000-8000-000000000099',
        email: body.email.trim().toLowerCase(),
        role: body.role,
        status: 'PENDING',
        invitedBy: SESSION.identityId,
        createdAt: at(0),
        expiresAt: at(7),
      };
      people.invitations.unshift(created);
      // The fields of the contract for a creation: the listing's, without who issued it, plus
      // the token, which no other answer carries.
      const { id, email, role, status, createdAt, expiresAt } = created;
      return {
        status: 201,
        headers: { Location: `${base}/invitations/${id}` },
        json: { id, email, role, status, createdAt, expiresAt, token: INVITATION_TOKEN },
      };
    }
    const invitation = resource.match(/^\/invitations\/([^/]+)$/);
    if (invitation && method === 'DELETE') {
      people.invitations.find(({ id }) => id === invitation[1]).status = 'REVOKED';
      return { status: 204 };
    }
    throw new Error(`The simulated backend has no answer for ${method} ${resource}`);
  }

  await page.route(`**${base}/**`, async (route) => {
    const request = route.request();
    const url = new URL(request.url());
    const resource = url.pathname.slice(base.length);
    const method = request.method();
    const body = request.postDataJSON();
    // Recorded before anything is waited for, so the record is there as soon as the request is.
    people.requests.push({
      method,
      resource: `${resource}${url.search}`,
      body,
      csrf: request.headers()['x-xsrf-token'] ?? null,
    });
    const index = overrides.findIndex(
      (override) =>
        override.method === method &&
        (override.resource instanceof RegExp
          ? override.resource.test(resource)
          : override.resource === resource),
    );
    if (index === -1) {
      return route.fulfill(answer(method, resource, url, body));
    }
    const [override] = overrides.splice(index, 1);
    if (override.wait) {
      await override.wait;
      return route.fulfill(answer(method, resource, url, body));
    }
    return route.fulfill(override.answer);
  });
  return people;
}
