/**
 * The people of an organization by name, and nothing else about them.
 *
 *   GET /app/api/v1/organizations/{tenantId}/collaborators?limit=&cursor=
 *
 * Every active member, with the name of their last sign-in. It is what a screen reads to write a
 * name where another answer gives an identifier (people-directory.js), and to choose whom to add
 * to a project. The role, the status and the dates of each person are in the administrative list
 * (organization-members.js), which fewer roles are answered.
 *
 * Answered to every role but leitor; the backend decides on each request, with the role the
 * person has at that moment.
 */
import { withQuery } from './http-client.js';

/**
 * @typedef {object} Collaborator
 * @property {string} identityId identifier of the person in the platform
 * @property {string | null} displayName name from the person's last sign-in, when there is one
 */

/**
 * Reads one page of the people of the organization: identifier and name.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope the organization on screen
 * @param {object} page
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Collaborator[], nextCursor }`
 * @throws {import('./problem.js').ApiError} `403` for the role of leitor
 */
export function listCollaborators(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/collaborators', { limit, cursor }), { signal });
}
