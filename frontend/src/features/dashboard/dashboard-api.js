/**
 * The numbers of an organization, for its overview. Its latest events are read from the audit
 * trail (audit-trail.js).
 *
 * Backend contract (openapi/nexus-api.yaml), under `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET /summary?today=AAAA-MM-DD   projects by status, the tasks of the active ones by status,
 *                                   how many open tasks are late, and the active members. Every
 *                                   role reads it, over what it may read: `scope` says whether the
 *                                   numbers are of the whole organization or only of the projects
 *                                   the person participates in. `activeMembers` is null for a role
 *                                   that may not see the people.
 *
 * The totals are counted by the backend. Nothing here walks the pages of a list to add them up:
 * the numbers would be of different instants, and it would cost one request per page per project.
 */
import { withQuery } from '../../shared/api/http-client.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * @typedef {object} Summary
 * @property {'ORGANIZATION' | 'ASSIGNED'} scope what the projects and tasks cover: all of the
 *   organization's, or the projects the person participates in
 * @property {{ active: number, archived: number }} projects the projects, by status
 * @property {{ todo: number, inProgress: number, blocked: number, done: number, canceled: number, overdue: number }} tasks
 *   the tasks of the active projects, by status; `overdue` is part of the open ones
 * @property {number | null} activeMembers how many people participate in the organization; null
 *   for a role that may not see them, which is not zero
 */

/**
 * Reads the numbers of the organization.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} options
 * @param {string} options.today the day where the person is, `AAAA-MM-DD` (dates.js): a due date
 *   has no time zone, so only the browser knows whether it has passed
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<Summary>}
 * @throws {import('../../shared/api/problem.js').ApiError} a refusal of the organization or a
 *   failure of the service
 */
export async function readSummary(scope, { today, signal }) {
  return /** @type {Summary} */ (await scope.request(withQuery('/summary', { today }), { signal }));
}
