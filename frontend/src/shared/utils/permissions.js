/**
 * What the interface offers to each role, for the people, the projects and the tasks of an
 * organization.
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
 *   read projects         every role. Proprietário and administrador read all of them; the other
 *                         roles, the ones they participate in. Which ones is the backend's answer
 *                         and never decided here
 *   create a project      proprietário, administrador, gestor
 *   edit and archive a    proprietário and administrador, any project; gestor, the ones they
 *   project, manage its   participate in, which are the only ones a gestor is answered
 *   participants
 *   create, edit and      the roles that manage the project; a task is assigned only to a
 *   assign a task         participant who is not a leitor, which the backend decides
 *   change the status     the roles that manage the project, on any task; membro, on the
 *   of a task             tasks assigned to them, and nothing else about those; leitor, never
 *   names of the people   every role but leitor (the list of collaborators)
 *   contract the plan     proprietário
 *   read the audit trail  proprietário and administrador
 *   settings page         proprietário and administrador. The data on it are readable by every
 *                         role, and the overview shows them: the page is for who administers
 *   rename the            proprietário
 *   organization
 */
import { ROLE_CODES } from './roles.js';

/** @typedef {import('./roles.js').RoleCode} RoleCode */

/** Roles that see the administrative list of members (role, status and dates). */
const MEMBER_LIST_ROLES = new Set(['OWNER', 'ADMIN', 'MANAGER']);

/**
 * Roles that change roles, remove members, work with invitations, open the settings, and read
 * every project and the audit trail.
 */
const ADMINISTRATION_ROLES = new Set(['OWNER', 'ADMIN']);

/** Roles that create projects and manage the ones they can read. */
const PROJECT_MANAGEMENT_ROLES = new Set(['OWNER', 'ADMIN', 'MANAGER']);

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

/**
 * Whether a role is offered the creation of a project.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canCreateProject(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is offered the changes to a project it can read: its name and description, its
 * archiving and its participants.
 *
 * A gestor manages only the projects they participate in, and those are the only ones the API
 * answers to a gestor: a project on screen is one this rule applies to. Removed from it in the
 * meantime, the gestor is refused like anybody else, and the page handles the refusal.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canManageProject(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is offered the creation, the edition and the assignment of the tasks of a
 * project it can read.
 *
 * The same roles that manage the project, and a permission of its own in the matrix.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canManageTasks(role) {
  return PROJECT_MANAGEMENT_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a person is offered the change of status of a task.
 *
 * @param {unknown} role the person's role in the organization
 * @param {boolean} assigned whether the task is assigned to that person
 * @returns {boolean}
 */
export function canChangeTaskStatus(role, assigned) {
  return canManageTasks(role) || (role === 'MEMBER' && assigned);
}

/**
 * Whether a role is answered the names of the people of the organization (the list of
 * collaborators), which is where a project finds the name of a participant.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canListCollaborators(role) {
  return ROLE_CODES.includes(/** @type {RoleCode} */ (role)) && role !== 'VIEWER';
}

/**
 * Whether a role is answered every project of the organization, and not only the ones the person
 * participates in.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function readsAllProjects(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is answered the audit trail of the organization: who did what, and when.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canReadAudit(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is offered the settings of the organization.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canOpenSettings(role) {
  return ADMINISTRATION_ROLES.has(/** @type {string} */ (role));
}

/**
 * Whether a role is offered the change of name of the organization: only a proprietário makes it.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canRenameOrganization(role) {
  return role === 'OWNER';
}

/**
 * Whether a role is shown the way to contract a plan: only a proprietário contracts.
 *
 * @param {unknown} role the person's role in the organization
 * @returns {boolean}
 */
export function canContractPlan(role) {
  return role === 'OWNER';
}
