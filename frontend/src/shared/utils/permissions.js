/**
 * What the interface offers to each role, for the people of an organization.
 *
 * This is a copy, for the screen, of rules the backend owns (the permission matrix in
 * docs/product/ACCESS_CONTROL_MATRIX.md, enforced by the `access` module). It exists so that a
 * person is not shown a button that can only be refused, and so that a page a role cannot read is
 * not requested just to draw the refusal.
 *
 * It grants nothing. Every request is judged again by the backend with the role the person has at
 * that moment, which may no longer be the one the page was opened with: a button offered here can
 * still be refused, and the screens handle that refusal. A rule that is wrong here shows or hides
 * a control; it cannot open anything.
 *
 * The rules:
 *
 *   members list          proprietário, administrador, gestor
 *   change role, remove   proprietário, on anyone; administrador, on whoever is not a proprietário
 *   roles granted         proprietário, any; administrador, any but proprietário
 *   invitations           proprietário and administrador list and create; an administrador does
 *                         not create or revoke an invitation for the role of proprietário
 */
import { ROLE_CODES } from './roles.js';

/** @typedef {import('./roles.js').RoleCode} RoleCode */

/** Roles that see the administrative list of members (role, status and dates). */
const MEMBER_LIST_ROLES = new Set(['OWNER', 'ADMIN', 'MANAGER']);

/** Roles that change roles, remove members and work with invitations. */
const ADMINISTRATION_ROLES = new Set(['OWNER', 'ADMIN']);

/**
 * Whether a role is offered the list of members.
 *
 * @param {unknown} role the person's role in the organization, as the API names it
 * @returns {boolean}
 */
export function canListMembers(role) {
  return MEMBER_LIST_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is offered the invitations: their list, the creation and the revocation.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canManageInvitations(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * The roles a person may give to somebody else, by invitation or by a change of role.
 *
 * @param {unknown} actorRole the role of whoever acts
 * @returns {RoleCode[]} from the widest authority to the narrowest; empty for a role that grants
 *   none
 */
export function grantableRoles(actorRole) {
  if (actorRole === 'OWNER') {
    return [...ROLE_CODES];
  }
  if (actorRole === 'ADMIN') {
    return ROLE_CODES.filter((role) => role !== 'OWNER');
  }
  return [];
}

/**
 * Whether a person is offered the change of role and the removal of a member.
 *
 * @param {unknown} actorRole the role of whoever acts
 * @param {unknown} targetRole the role the member has now
 * @returns {boolean}
 */
export function canAdministerMember(actorRole, targetRole) {
  return actorRole === 'OWNER' || (actorRole === 'ADMIN' && targetRole !== 'OWNER');
}

/**
 * Whether a person is offered the revocation of an invitation.
 *
 * @param {unknown} actorRole the role of whoever acts
 * @param {unknown} invitationRole the role the invitation grants
 * @returns {boolean}
 */
export function canRevokeInvitation(actorRole, invitationRole) {
  // The same condition as for a member: what an administrador may not touch is the proprietário.
  return canAdministerMember(actorRole, invitationRole);
}
