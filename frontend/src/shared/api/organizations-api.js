/**
 * The organizations of the signed-in person: which ones they belong to, creating one and reading
 * one.
 *
 * Backend contract (openapi/nexus-api.yaml):
 *
 *   GET  /app/api/v1/organizations             the organizations in which the person has an
 *                                              active membership, each with their role and its
 *                                              status. A suspended organization is listed, with
 *                                              `SUSPENDED`; one whose membership was revoked is
 *                                              not. Belonging to none is an empty list, not an
 *                                              error.
 *   POST /app/api/v1/organizations             creates an organization and makes the person its
 *                                              owner, in one transaction. Requires
 *                                              `Idempotency-Key`.
 *   GET  /app/api/v1/organizations/{tenantId}  one organization, when the person is an active
 *                                              member of it. `403 tenant.suspended` for a
 *                                              suspended one, `404 tenant.not_found` for anything
 *                                              else, without telling "does not exist" from "is not
 *                                              yours".
 *
 * This list is where every organization identifier the interface uses comes from. The backend
 * resolves the organization of each request against the membership again, so a list that went
 * stale, or an identifier typed into the address, changes which request is refused and nothing
 * else.
 */
import { isOrganizationId } from '../utils/identifiers.js';
import { request } from './http-client.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from './problem.js';

/**
 * @typedef {object} MyOrganization
 * @property {string} id identifier of the organization (the tenant of its routes)
 * @property {string} name name given by whoever created it; data, always written as text
 * @property {string} slug short name, unique in the platform
 * @property {'ACTIVE' | 'SUSPENDED'} status whether it accepts operations
 * @property {import('../utils/roles.js').RoleCode} role the person's role in it
 */

/**
 * @typedef {object} CreatedOrganization
 * @property {string} id identifier of the new organization
 * @property {string} name its name, as stored
 * @property {string} slug its short name, as stored
 */

/**
 * Whether an entry of the list has what every screen relies on: an identifier that can become an
 * address and a request path, and the two texts that are shown.
 *
 * @param {unknown} item an entry of `items`, as received
 * @returns {boolean} true when the entry can be shown and addressed
 */
function isListedOrganization(item) {
  const { id, name, slug } = /** @type {Record<string, unknown>} */ (item ?? {});
  return isOrganizationId(id) && typeof name === 'string' && typeof slug === 'string';
}

/**
 * Lists the organizations of the signed-in person.
 *
 * An answer that is not the contract's is treated as a failure, never as "no organization" and
 * never as a shorter list: the difference decides whether a person is sent to create one, and a
 * defect in between must not look like a first access or silently hide where they work.
 *
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<MyOrganization[]>} the organizations, in the order the backend lists them
 * @throws {ApiError} when the request fails or the answer is not the contract's
 */
export async function listMyOrganizations({ signal } = {}) {
  const page = /** @type {{ items?: unknown } | null} */ (
    await request('/organizations', { signal })
  );
  if (!Array.isArray(page?.items) || !page.items.every(isListedOrganization)) {
    throw new ApiError({ status: 200, code: UNEXPECTED_RESPONSE_CODE });
  }
  return /** @type {MyOrganization[]} */ (page.items);
}

/**
 * Creates an organization owned by the signed-in person.
 *
 * The key is the person's intent (idempotency.js): the same key sent again with the same content
 * is answered with the organization already created, so repeating after a lost answer cannot
 * create two. The caller keeps the key for as long as the content is the same.
 *
 * @param {object} organization
 * @param {string} organization.name name of the organization, 1 to 150 characters
 * @param {string} organization.slug short name, 3 to 63 lower-case letters, digits and hyphens
 * @param {object} options
 * @param {string} options.idempotencyKey key of this intent, from `createIdempotentIntent`
 * @returns {Promise<CreatedOrganization>} the organization as created
 * @throws {ApiError} `400` for a refused name or slug, `409 organization.slug_unavailable` for a
 *   slug in use, `429` when the person created too many in a short time
 */
export function createOrganization({ name, slug }, { idempotencyKey }) {
  return /** @type {Promise<CreatedOrganization>} */ (
    request('/organizations', { method: 'POST', body: { name, slug }, idempotencyKey })
  );
}

/**
 * Reads one organization through its scope.
 *
 * Asked through the scope, not by path, so the request is cancelled and its answer discarded when
 * the person leaves that organization (organization-scope.js).
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope the organization to read
 * @returns {Promise<MyOrganization>} the organization, with the person's role in it
 * @throws {ApiError} `403 tenant.suspended`, `404 tenant.not_found`, or a failure of the service
 */
export function readOrganization(scope) {
  return /** @type {Promise<MyOrganization>} */ (scope.request(''));
}
