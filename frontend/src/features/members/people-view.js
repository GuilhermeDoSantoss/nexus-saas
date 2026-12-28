/**
 * What the members list and the invitations list share: how a person is named, how a role is
 * written, and what each list is created with.
 *
 * Both lists are parts of one page (members-page.js) and change each other: removing or demoting
 * a member revokes invitations. A list therefore never refreshes itself alone and never decides
 * what a failure means for the page; it tells the page, through the host every page of an
 * organization has (organization-page-host.js).
 */
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

/** @typedef {import('../../shared/api/organization-members.js').Member} Member */

/**
 * What every list of the page is created with.
 *
 * @typedef {object} PeopleContext
 * @property {import('../../shared/api/session-api.js').Session} session the signed-in session
 * @property {import('../../shared/api/organizations-api.js').MyOrganization} organization the
 *   organization on screen, as the backend listed it for this person
 * @property {import('../../shared/api/organization-scope.js').OrganizationScope} scope the scope
 *   every request of the page goes through
 * @property {import('../../shared/components/organization-page-host.js').OrganizationPageHost} page
 *   what the list asks of the page
 */

/** The role of whoever acts changed while the request ran: nothing was applied. */
export const ACTOR_CHANGED = {
  title: 'Seu papel mudou durante a ação',
  message:
    'Nada foi alterado. Atualize a página para ver o que o seu papel permite agora e tente de novo.',
};

/**
 * The name a member is shown by.
 *
 * The name comes from the person's last sign-in and may be absent; the end of the identifier then
 * tells two unnamed people apart. It is always absent for a member that was removed: the
 * application answers names only for whoever participates in the organization at that moment, so
 * the label says "removed" and does not suggest a person who never had a name.
 *
 * @param {Member} member
 * @returns {string}
 */
export function nameOf(member) {
  const name = typeof member.displayName === 'string' ? member.displayName.trim() : '';
  if (name) {
    return name;
  }
  const label = member.status === 'REVOKED' ? 'Pessoa removida' : 'Pessoa sem nome';
  const id = typeof member.identityId === 'string' ? member.identityId : '';
  return id ? `${label} (final ${id.slice(-4)})` : label;
}

/** A neutral badge with the label of a role. */
export function roleBadge(role) {
  return el('span', { className: 'badge nx-badge', text: describeRole(role).label });
}
