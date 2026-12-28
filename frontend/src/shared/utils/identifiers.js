/**
 * The form of the identifiers the interface receives from the API and later puts into an address.
 *
 * An identifier is data: it arrives in a response, travels in the address of a page and comes back
 * as part of a request path. This module is the single place that says what one looks like, so the
 * check made before building a path (organization-scope.js) and the check made when reading an
 * address (app-routes.js) cannot drift apart.
 *
 * None of this is access control. A well-formed identifier of somebody else's organization passes
 * here and is refused by the backend, which resolves it against the person's active membership.
 */

/**
 * Canonical text form of a version 4 UUID, in either letter case: the form the backend accepts for
 * the identifier of an organization (TenantId) and of a person (IdentityId). It checks the variant
 * too (the first digit of the fourth group), and so does this.
 */
const VERSION_4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/**
 * Canonical text form of a UUID of any version: the form of the identifier of everything else the
 * API names inside an organization (a member, an invitation, a project, a task).
 */
const RESOURCE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Whether a value has the form of an organization identifier.
 *
 * @param {unknown} value what an address, a response or a caller supplied
 * @returns {value is string} true only for the canonical text form of a version 4 UUID
 */
export function isOrganizationId(value) {
  return typeof value === 'string' && VERSION_4.test(value);
}

/**
 * Whether a value has the form of the identifier of a person.
 *
 * Stricter than {@link isResourceId}, and asked before an identifier that came from an address
 * goes into a query: the backend refuses the whole request when it is not a version 4 UUID.
 *
 * @param {unknown} value what an address supplied
 * @returns {value is string} true only for the canonical text form of a version 4 UUID
 */
export function isIdentityId(value) {
  return typeof value === 'string' && VERSION_4.test(value);
}

/**
 * Whether a value has the form of the identifier of a resource of an organization.
 *
 * Asked before an identifier received in a response becomes a segment of a request path: whatever
 * is not an identifier never reaches a path.
 *
 * @param {unknown} value what a response or a caller supplied
 * @returns {value is string} true only for the canonical text form of a UUID
 */
export function isResourceId(value) {
  return typeof value === 'string' && RESOURCE_ID.test(value);
}
