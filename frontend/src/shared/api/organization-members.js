/**
 * The administrative list of the members of an organization: name, role, status and dates.
 *
 *   GET /app/api/v1/organizations/{tenantId}/members?status=&limit=&cursor=
 *
 * Read by the screen that administers the members and by the one that assigns a task, which needs
 * the role of each person: a leitor cannot be given one. That is why it is here and not in either
 * of them. What changes a member is in the screen that offers it (features/members).
 *
 * Answered to proprietário, administrador and gestor; the backend decides on each request, with
 * the role the person has at that moment.
 */
import { withQuery } from './http-client.js';

/** @typedef {import('./organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../utils/roles.js').RoleCode} RoleCode */

/**
 * @typedef {object} Member
 * @property {string} identityId identifier of the person in the platform
 * @property {string | null} displayName name from the person's last sign-in; data, written as
 *   text. `null` for a person without one and, always, for a member that was removed
 * @property {RoleCode} role the person's role in the organization
 * @property {'ACTIVE' | 'REVOKED'} status whether the membership is in force
 * @property {string} joinedAt instant the membership began
 * @property {string | null} revokedAt instant it was revoked, when it was
 */

/**
 * Reads one page of the members of the organization.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} page
 * @param {'ACTIVE' | 'REVOKED'} page.status which memberships to list
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Member[], nextCursor }`, checked by the pager
 * @throws {import('./problem.js').ApiError} `403` when the role may not list members, or a failure
 *   of the service
 */
export function listMembers(scope, { status, cursor, limit, signal }) {
  return scope.request(withQuery('/members', { status, limit, cursor }), { signal });
}
