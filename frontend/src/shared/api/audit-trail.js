/**
 * The audit trail of an organization: who did what, to which item, and when.
 *
 *   GET /app/api/v1/organizations/{tenantId}/audit
 *         ?action=&resourceType=&resourceId=&from=&to=&limit=&cursor=
 *
 * Newest first. The filters are exact and are combined ("and"). `from` is included and `to` is not,
 * and both are instants. A cursor only continues the filters it was issued for: with others it is
 * refused, and the pager goes back to the first page (cursor-pager.js).
 *
 * Answered to proprietário and administrador only. The trail is append-only and keeps
 * identifiers, never the name of a project, of a task or of an invited person
 * (docs/architecture/AUDIT.md). The one name in it is the current name of whoever acted.
 *
 * There is no filter by person: the contract has none.
 */
import { withQuery } from './http-client.js';

/** @typedef {import('../utils/audit-events.js').AuditEvent} AuditEvent */

/**
 * Reads one page of the trail.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope the organization on screen
 * @param {object} options
 * @param {string | null} [options.action] only this action, as the catalog names it
 * @param {string | null} [options.resourceType] only events of this type of item
 * @param {string | null} [options.resourceId] only events of this item
 * @param {string | null} [options.from] only from this instant on, itself included
 * @param {string | null} [options.to] only before this instant
 * @param {string | null} [options.cursor] position of the page; null for the first
 * @param {number} options.limit events per page
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<{ items: AuditEvent[], nextCursor: string | null }>}
 * @throws {import('./problem.js').ApiError} `403` for a role that does not read the trail
 */
export async function listAuditEvents(
  scope,
  { action, resourceType, resourceId, from, to, cursor, limit, signal },
) {
  return /** @type {{ items: AuditEvent[], nextCursor: string | null }} */ (
    await scope.request(
      withQuery('/audit', { action, resourceType, resourceId, from, to, limit, cursor }),
      { signal },
    )
  );
}
