/**
 * One organization, and the change of its name.
 *
 * Backend contract (openapi/nexus-api.yaml), under `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET    the organization as the person sees it, for every role, with the `ETag` of its version.
 *   PATCH  `{ name }` with `If-Match`, for a proprietário. `412 organization.version_mismatch` when
 *          the version is no longer the one named; a name equal to the current one changes nothing
 *          and is a success.
 *
 * The tag names the version of the organization and the role it was answered to. It is handed back
 * exactly as it was received. Who may change the name is judged before the version: a person who
 * lost the role is answered `403`, and never learns whether the version was the current one.
 *
 * Nothing else of an organization can be changed: the short name and the identifier are
 * definitive, and the status belongs to the operators of the platform.
 */

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../../shared/api/organizations-api.js').MyOrganization} MyOrganization */

/**
 * Reads the organization of a scope.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<{ value: MyOrganization, etag: string }>} `role` is the one the person has now
 * @throws {import('../../shared/api/problem.js').ApiError} `403 tenant.suspended`, `404
 *   tenant.not_found`, or a failure of the service
 */
export async function readOrganization(scope, { signal } = {}) {
  return /** @type {{ value: MyOrganization, etag: string }} */ (
    await scope.requestVersioned('', { signal })
  );
}

/**
 * Changes the name of the organization.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} name the new name, 1 to 150 characters
 * @param {string} etag the tag of the version the person saw
 * @returns {Promise<{ value: MyOrganization, etag: string }>} the organization as stored
 * @throws {import('../../shared/api/problem.js').ApiError} `400 organization.invalid_name`, `403`
 *   for a role that does not change it, `409 organization.membership_changed_concurrently`, `412
 *   organization.version_mismatch`
 */
export async function renameOrganization(scope, name, etag) {
  return /** @type {{ value: MyOrganization, etag: string }} */ (
    await scope.requestVersioned('', { method: 'PATCH', body: { name }, ifMatch: etag })
  );
}
