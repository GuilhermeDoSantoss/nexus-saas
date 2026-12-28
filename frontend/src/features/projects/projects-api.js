/**
 * The projects of an organization: the list, one project, its participants, and the two reads a
 * project screen needs from the organization (the usage of the plan and the names of its people).
 *
 * Backend contract (openapi/nexus-api.yaml), every path under
 * `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET    /projects?limit=&cursor=           newest first. Proprietário and administrador are
 *                                             answered every project; the other roles, the ones
 *                                             they participate in. The contract has no filter.
 *   POST   /projects                          `{ name, description? }`: creates a project. `409
 *                                             entitlements.quota_exceeded` when the plan has no
 *                                             slot left. No idempotency key.
 *   GET    /projects/{id}                     one project, with the `ETag` of its version. `404
 *                                             project.not_found` for one that does not exist, is
 *                                             of another organization or is not visible to the
 *                                             role: the same answer for the three.
 *   PATCH  /projects/{id}                     `{ name?, description? }` with `If-Match`. An absent
 *                                             field keeps its value; `description: null` removes
 *                                             it. `412` when the version is no longer the one
 *                                             named, `409 project.archived` for an archived one.
 *   DELETE /projects/{id}                     with `If-Match`: archives. Nothing is deleted, the
 *                                             project becomes read-only and gives its slot back.
 *                                             There is no way back.
 *   GET    /projects/{id}/members             the participants: identifier and date, no name.
 *   PUT    /projects/{id}/members/{identity}  adds a participant; repeating it changes nothing.
 *   DELETE /projects/{id}/members/{identity}  removes a participant; in the same transaction the
 *                                             tasks the person had in the project lose their
 *                                             assignee. Repeating it changes nothing.
 *   GET    /usage                             plan in force, limit, active projects, slots left.
 *                                             Every role; nothing financial.
 *   GET    /collaborators?limit=&cursor=      the active members, identifier and name only. Every
 *                                             role but leitor.
 *
 * Every request goes through the scope of the organization on screen (organization-scope.js), and
 * an identifier becomes part of a path only after its form was checked (resource-path.js). The
 * tag of a version is handed back exactly as it was received (http-client.js). Nothing here is
 * repeated on failure: the screens decide what a failure means.
 *
 * Who may do what is decided by the backend on each request, with the role the person has at
 * that moment.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { resourcePath } from '../../shared/api/resource-path.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * @typedef {object} Project
 * @property {string} id identifier of the project
 * @property {string} name name of the project; data typed by a person, written as text
 * @property {string | null} description what the project is about, when somebody wrote it
 * @property {'ACTIVE' | 'ARCHIVED'} status an archived project is read-only, for good
 * @property {string} createdAt instant it was created
 * @property {string} updatedAt instant of its last change
 */

/**
 * @typedef {object} Participant
 * @property {string} identityId identifier of the person in the platform
 * @property {string} assignedAt instant the person became a participant
 */

/**
 * @typedef {object} Usage
 * @property {'FREE' | 'PRO'} plan the plan whose limit is in force now
 * @property {number} activeProjectLimit how many active projects the plan allows
 * @property {number} activeProjects how many active projects the organization has
 * @property {number} slotsLeft how many more can be created; zero at or above the limit
 * @property {boolean} overLimit true when a plan that ended left more active projects than the
 *   plan in force allows
 * @property {string} asOf instant the numbers were read
 */

/**
 * @typedef {object} Collaborator
 * @property {string} identityId identifier of the person in the platform
 * @property {string | null} displayName name from the person's last sign-in, when there is one
 */

/** The most the API answers in one page (openapi/nexus-api.yaml, `limit`). */
export const LARGEST_PAGE = 100;

/** The path of a project, or of what belongs to it, from the identifier the API answered. */
const projectPath = (projectId, rest = '') => `${resourcePath('/projects', projectId)}${rest}`;

/**
 * Reads one page of the projects the person is answered, newest first.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} page
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Project[], nextCursor }`, checked by the pager
 * @throws {import('../../shared/api/problem.js').ApiError} a refusal of the organization or a
 *   failure of the service
 */
export function listProjects(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/projects', { limit, cursor }), { signal });
}

/**
 * Creates a project.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} project
 * @param {string} project.name name of the project
 * @param {string | null} project.description what it is about; null for none
 * @returns {Promise<Project>} the project as stored
 * @throws {import('../../shared/api/problem.js').ApiError} `409 entitlements.quota_exceeded` when
 *   the plan has no slot left, `400` for a name or a description the API refuses, `403` when the
 *   role does not create projects
 */
export async function createProject(scope, { name, description }) {
  // An absent description is left out: the creation takes text, and nothing means "none".
  const body = description === null ? { name } : { name, description };
  return /** @type {Project} */ (await scope.request('/projects', { method: 'POST', body }));
}

/**
 * Reads one project with the tag of the version read.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {{ signal?: AbortSignal }} [options] `signal` cancels the request when aborted
 * @returns {Promise<{ value: Project, etag: string }>}
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.not_found` when there is
 *   no such project for this person
 */
export function readProject(scope, projectId, { signal } = {}) {
  return scope.requestVersioned(projectPath(projectId), { signal });
}

/**
 * Changes the name or the description of a project, on the version the person saw.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {{ name?: string, description?: string | null }} changes only the fields that change;
 *   `description: null` removes the description
 * @param {string} etag the tag of the version the change was made on, as it was received
 * @returns {Promise<{ value: Project, etag: string }>} the project as stored, with its new tag
 * @throws {import('../../shared/api/problem.js').ApiError} `412 project.version_mismatch` when
 *   somebody changed the project meanwhile, `409 project.archived`, `404 project.not_found`,
 *   `403` when the role does not allow it
 */
export function updateProject(scope, projectId, changes, etag) {
  return scope.requestVersioned(projectPath(projectId), {
    method: 'PATCH',
    body: changes,
    ifMatch: etag,
  });
}

/**
 * Archives a project, on the version the person saw.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {string} etag the tag of the version on screen, as it was received
 * @returns {Promise<unknown>} nothing: the API answers `204`
 * @throws {import('../../shared/api/problem.js').ApiError} `412 project.version_mismatch` when
 *   the project changed meanwhile, which includes having been archived already
 */
export function archiveProject(scope, projectId, etag) {
  return scope.request(projectPath(projectId), { method: 'DELETE', ifMatch: etag });
}

/**
 * Reads one page of the participants of a project.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {object} page
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Participant[], nextCursor }`, checked by the pager
 */
export function listParticipants(scope, projectId, { cursor, limit, signal }) {
  return scope.request(withQuery(projectPath(projectId, '/members'), { limit, cursor }), {
    signal,
  });
}

/**
 * Adds a person of the organization to a project. Adding who already participates changes
 * nothing.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {string} identityId identifier of the person, as the API answered it
 * @returns {Promise<unknown>} nothing: the API answers `204`
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.member_not_found` when
 *   the person is not an active member of the organization, `409 project.archived`, `403`
 */
export function addParticipant(scope, projectId, identityId) {
  return scope.request(resourcePath(projectPath(projectId, '/members'), identityId), {
    method: 'PUT',
  });
}

/**
 * Removes a participant from a project; the tasks the person had in it lose their assignee.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {string} identityId identifier of the person, as the API answered it
 * @returns {Promise<unknown>} nothing: the API answers `204`
 * @throws {import('../../shared/api/problem.js').ApiError} the same refusals as
 *   {@link addParticipant}
 */
export function removeParticipant(scope, projectId, identityId) {
  return scope.request(resourcePath(projectPath(projectId, '/members'), identityId), {
    method: 'DELETE',
  });
}

/**
 * Reads the usage of the plan of the organization.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {{ signal?: AbortSignal }} [options] `signal` cancels the request when aborted
 * @returns {Promise<Usage>}
 */
export async function readUsage(scope, { signal } = {}) {
  return /** @type {Usage} */ (await scope.request('/usage', { signal }));
}

/**
 * Reads one page of the people of the organization: identifier and name.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} page
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Collaborator[], nextCursor }`
 * @throws {import('../../shared/api/problem.js').ApiError} `403` for the role of leitor
 */
export function listCollaborators(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/collaborators', { limit, cursor }), { signal });
}
