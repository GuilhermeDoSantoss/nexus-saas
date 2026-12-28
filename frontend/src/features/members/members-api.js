/**
 * The people of an organization: its members and the invitations that bring new ones.
 *
 * Backend contract (openapi/nexus-api.yaml), every path under
 * `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET    /members?status=&limit=&cursor=   the administrative list: name, role, status and
 *                                            dates. `status` is `ACTIVE` (the default) or
 *                                            `REVOKED`. For proprietário, administrador, gestor.
 *   PATCH  /members/{identityId}             `{ role }`: changes the role of a member.
 *   DELETE /members/{identityId}             removes a member. In the same transaction the person
 *                                            leaves the projects, every task assigned to them
 *                                            loses the assignee and the pending invitations they
 *                                            issued are revoked.
 *   GET    /invitations?limit=&cursor=       the invitations, newest first, with the status in
 *                                            force. Never the token. For proprietário and
 *                                            administrador.
 *   POST   /invitations                      `{ email, role }`: creates an invitation and answers
 *                                            its token, this one time. The backend sends no
 *                                            e-mail: whoever invites delivers the link.
 *   DELETE /invitations/{invitationId}       revokes a pending invitation.
 *
 * Every request goes through the scope of the organization on screen (organization-scope.js), so
 * none of them can address another organization and all of them are cancelled when the person
 * leaves. An identifier received in a response is checked for form before it becomes part of a
 * path. None of the changes carries an idempotency key, because the API offers none for them: a
 * change that ends without an answer is never repeated here, and the screen tells the person to
 * check the list first.
 *
 * Who may do what is decided by the backend on each request, with the role the person has at
 * that moment.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from '../../shared/api/problem.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { invitationLink } from './invitation-token.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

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
 * @typedef {object} Invitation
 * @property {string} id identifier of the invitation
 * @property {string} email address the invitation was issued to; data, written as text
 * @property {RoleCode} role role the invitation grants
 * @property {'PENDING' | 'ACCEPTED' | 'REVOKED' | 'EXPIRED'} status status in force
 * @property {string} invitedBy identifier of the person who issued it
 * @property {string} createdAt instant it was created
 * @property {string} expiresAt instant it stops being accepted
 */

/**
 * @typedef {object} CreatedInvitation
 * @property {string} email address the invitation was issued to, as stored
 * @property {RoleCode} role role the invitation grants
 * @property {string} expiresAt instant it stops being accepted
 * @property {string} link the link to deliver, with the token in its fragment. It exists only in
 *   this value: the API never answers it again
 */

/**
 * The path of one resource, from an identifier received in a response.
 *
 * @param {string} collection path of the collection, for instance `/members`
 * @param {unknown} id identifier of the resource
 * @returns {string} the path of the resource under the organization
 * @throws {TypeError} when `id` does not have the form of an identifier
 */
function resourcePath(collection, id) {
  if (!isResourceId(id)) {
    throw new TypeError('A resource path needs the identifier the backend listed');
  }
  return `${collection}/${id}`;
}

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
 * @throws {ApiError} `403` when the role may not list members, or a failure of the service
 */
export function listMembers(scope, { status, cursor, limit, signal }) {
  return scope.request(withQuery('/members', { status, limit, cursor }), { signal });
}

/**
 * Changes the role of a member.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} identityId identifier of the member, as the list answered it
 * @param {RoleCode} role the new role
 * @returns {Promise<unknown>} `{ identityId, role }` as stored
 * @throws {ApiError} `403` when the role of whoever asks does not allow it, `409
 *   organization.last_owner` when the member is the only proprietário, and the other refusals of
 *   the contract
 */
export function changeMemberRole(scope, identityId, role) {
  return scope.request(resourcePath('/members', identityId), { method: 'PATCH', body: { role } });
}

/**
 * Removes a member from the organization.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} identityId identifier of the member, as the list answered it
 * @returns {Promise<unknown>} nothing: the API answers `204`
 * @throws {ApiError} the same refusals as {@link changeMemberRole}
 */
export function removeMember(scope, identityId) {
  return scope.request(resourcePath('/members', identityId), { method: 'DELETE' });
}

/**
 * Reads one page of the invitations of the organization, newest first.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} page
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Invitation[], nextCursor }`, checked by the pager
 * @throws {ApiError} `403` when the role may not list invitations, or a failure of the service
 */
export function listInvitations(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/invitations', { limit, cursor }), { signal });
}

/**
 * Creates an invitation and answers the link to deliver.
 *
 * The token arrives once and is turned into the link right here, so no other part of the screen
 * ever holds it loose. An answer without a usable token is reported as a change whose outcome is
 * not known, which is what it is for the person: the invitation may exist, and its link cannot be
 * shown. The remedy is the same as for a lost link: revoke it and create another.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {object} invitation
 * @param {string} invitation.email address of the person invited
 * @param {RoleCode} invitation.role role the invitation grants
 * @returns {Promise<CreatedInvitation>} the invitation with its link
 * @throws {ApiError} `409 invitation.already_pending` when the address already has a pending
 *   invitation, `400 invitation.invalid_email`, `403` when the role may not be granted by whoever
 *   asks, and the other refusals of the contract
 */
export async function createInvitation(scope, { email, role }) {
  const created = /** @type {Record<string, unknown> | null} */ (
    await scope.request('/invitations', { method: 'POST', body: { email, role } })
  );
  const link = invitationLink(created?.token);
  if (link === null || typeof created?.email !== 'string') {
    throw new ApiError({ status: 201, code: UNEXPECTED_RESPONSE_CODE, write: true });
  }
  return {
    email: created.email,
    role: /** @type {RoleCode} */ (created.role),
    expiresAt: /** @type {string} */ (created.expiresAt),
    link,
  };
}

/**
 * Revokes a pending invitation: its link stops being accepted.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} invitationId identifier of the invitation, as the list answered it
 * @returns {Promise<unknown>} nothing: the API answers `204`
 * @throws {ApiError} `409 invitation.not_pending` when it was already accepted, revoked or
 *   expired, `404 invitation.not_found`, `403` when the role does not allow it
 */
export function revokeInvitation(scope, invitationId) {
  return scope.request(resourcePath('/invitations', invitationId), { method: 'DELETE' });
}
