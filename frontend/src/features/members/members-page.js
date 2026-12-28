/**
 * Members and invitations of one organization (`/members?organization=<id>`).
 *
 * Two lists and the changes each one accepts:
 *
 *   members      who participates and with which role, in force or removed. A proprietário or an
 *                administrador changes a role or removes somebody; a gestor only reads.
 *   invitations  who was invited, with the status in force. A proprietário or an administrador
 *                creates one, receives its link once, and revokes a pending one. A gestor does not
 *                see this list at all.
 *
 * This module is the page: which state it starts in, its layout, and what the two lists ask of
 * it. Each list is its own module (member-list.js, invitation-list.js).
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * the members and invitations routes of the organization (members-api.js). States of the page:
 *
 *   loading        the skeleton already in the document;
 *   content        the lists, each with its own loading, empty and error states (paged-list.js);
 *   no permission  the person's role does not read members: said plainly, with the way back;
 *   suspended      the organization is suspended: named, explained, nothing else shown;
 *   not found      the address names no organization of this person.
 *
 * Rules that matter when changing this:
 *
 * - What is offered follows the person's role (permissions.js), read from the list of their
 *   organizations when the page opened. That is a courtesy and never a control: the backend
 *   judges each request with the role in force at that moment, and every refusal is handled here.
 * - The organization comes from the address, is bound to an organization scope, and every
 *   request goes through that scope.
 * - No change is ever repeated by the page. None of these routes takes an idempotency key, so a
 *   change that ended without an answer is reported as unknown and the lists are read again,
 *   which is how the person finds out what happened before deciding to repeat.
 * - A change is confirmed first when it cannot simply be undone, and the confirmation says what
 *   else changes with it: removing somebody takes them out of the projects, leaves every task of
 *   theirs without an assignee and revokes the invitations they issued; a role below
 *   administrador revokes them too; the role of leitor unassigns the open tasks of active
 *   projects.
 * - The organization may stop being shown while the page is open: it was suspended, or the
 *   person was removed from it. Whatever finds that out, a change or a read of either list, the
 *   page replaces both lists with that state, offers no section of the organization and asks it
 *   for nothing more (`leavesPage`).
 * - A session that ended changed nothing and nothing can be read without one: the page says it
 *   (session-recovery.js) and the lists stay as they were, for the person to go on from after
 *   signing in again.
 * - The link of an invitation carries its token and exists only in the answer to the creation.
 *   It is shown once, in a dialog that cannot be closed by accident, and is kept nowhere: not in
 *   a variable that outlives the dialog, not in storage, not in a toast, not in a log.
 * - After a change both lists are read again: removing or demoting somebody revokes invitations.
 * - Names and e-mail addresses are data typed by people, written as text everywhere.
 */
import { Lock } from 'lucide';
import { describeError } from '../../shared/api/error-messages.js';
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { ApiError, isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { emptyState } from '../../shared/components/empty-state.js';
import { renderOrganizationNav } from '../../shared/components/organization-nav.js';
import {
  SUSPENDED_CODE,
  isOrganizationNotFound,
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { showToast } from '../../shared/components/toast.js';
import { organizationInAddress, overviewAddress } from '../../shared/utils/app-routes.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { el } from '../../shared/utils/dom.js';
import { canListMembers, canManageInvitations } from '../../shared/utils/permissions.js';
import { describeRole } from '../../shared/utils/roles.js';
import { INVITATION_VALIDITY, createInvitationList } from './invitation-list.js';
import { createMemberList } from './member-list.js';

const content = /** @type {HTMLElement} */ (document.getElementById('members-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as members.html declares it. */
const PAGE_TITLE = document.title;

/**
 * Draws the page for a person whose role reads members.
 *
 * @param {object} context
 * @param {import('../../shared/api/session-api.js').Session} context.session the signed-in session
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showPeople({ session, organization, scope }) {
  /** True once the page showed that the organization cannot be shown: the lists are gone. */
  let left = false;
  /**
   * What the lists ask of the page (people-view.js). Declared before them and using them: the
   * functions only run after both exist.
   *
   * @type {import('./people-view.js').PeoplePage}
   */
  const page = {
    refresh() {
      // A change that was in flight when the page left may still ask for this: an organization
      // that accepts no operation, or is no longer the person's, is asked for nothing.
      if (left) {
        return;
      }
      members.refresh();
      invitations?.refresh();
    },
    reportFailure(error, messages) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return;
      }
      if (isAnnouncedSessionLoss(error)) {
        // Nothing was changed and nothing can be read: the lists stay as they are.
        return;
      }
      const { title, message } = describeError(error, { messages });
      showToast({ variant: 'danger', title, message });
      // Whatever was refused, what is on screen may be what made the person ask for it.
      page.refresh();
    },
    leavesPage(error) {
      if (!(error instanceof ApiError)) {
        return false;
      }
      const suspended = error.code === SUSPENDED_CODE;
      if (!suspended && !isOrganizationNotFound(error)) {
        return false;
      }
      if (left) {
        // Two reads in flight may both bring the news: the state is drawn once.
        return true;
      }
      left = true;
      // Nothing in flight may be drawn over the state that replaces the lists.
      members.cancel();
      invitations?.cancel();
      // The button that asked for the change leaves with the lists. Without this, the keyboard
      // focus would fall to the document, and the person would be left nowhere in the page.
      const heldFocus = content.contains(document.activeElement);
      showContent(
        content,
        ...(suspended ? organizationSuspended(organization) : organizationNotFound()),
      );
      // As on a fresh load of either state: no section of this organization is offered anymore,
      // and the title of the document no longer names it.
      renderOrganizationNav(navigation, { organization: undefined, current: 'members' });
      document.title = PAGE_TITLE;
      if (heldFocus) {
        content.closest('main')?.focus({ preventScroll: true });
      }
      return true;
    },
  };
  const context = { session, organization, scope, page };
  const members = createMemberList(context);
  // A role that may not read invitations does not ask for them: the list is not even created.
  const invitations = canManageInvitations(organization.role)
    ? createInvitationList(context)
    : null;

  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `Membros · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Membros' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: invitations
            ? 'Quem participa desta organização, com qual papel, e quem foi convidado.'
            : 'Quem participa desta organização e com qual papel.',
        }),
      ]),
      invitations?.inviteButton('btn btn-primary'),
    ]),
    el('section', { className: 'card', attrs: { 'aria-labelledby': 'members-title' } }, [
      el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
        el('div', { className: 'nx-section-header' }, [
          el('h2', {
            className: 'card-title mb-0',
            text: 'Pessoas da organização',
            attrs: { id: 'members-title' },
          }),
          members.filter,
        ]),
        members.element,
      ]),
    ]),
    invitations
      ? el('section', { className: 'card', attrs: { 'aria-labelledby': 'invitations-title' } }, [
          el('div', { className: 'card-body nx-stack nx-stack--sm' }, [
            el('div', {}, [
              el('h2', {
                className: 'card-title',
                text: 'Convites',
                attrs: { id: 'invitations-title' },
              }),
              el('p', {
                className: 'text-secondary mb-0',
                text: `O Nexus não envia e-mail: ao criar um convite, você recebe um link para entregar à pessoa. O link aparece uma única vez e vale por ${INVITATION_VALIDITY}. Se ele se perder, revogue o convite e crie outro.`,
              }),
            ]),
            invitations.element,
          ]),
        ])
      : el('section', { className: 'nx-note', attrs: { 'aria-labelledby': 'invitations-title' } }, [
          el('h2', {
            className: 'nx-note__title',
            text: 'Convites',
            attrs: { id: 'invitations-title' },
          }),
          el('p', {
            className: 'nx-note__text',
            text: 'Quem é proprietário ou administrador desta organização convida novas pessoas e altera papéis. Com o seu papel, você consulta a lista de membros.',
          }),
        ]),
  );
  members.open();
  invitations?.open();
}

/**
 * Draws the state of a person whose role does not read members.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} organization
 * @returns {void}
 */
function showNoPermission(organization) {
  document.title = `Membros · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: Lock,
          title: 'Seu papel não dá acesso aos membros',
          description: `Em ${organization.name}, a lista de membros é de quem é proprietário, administrador ou gestor, e os convites, de quem é proprietário ou administrador. Seu papel aqui é ${describeRole(organization.role).label}.`,
          actions: [
            el('a', {
              className: 'btn btn-secondary',
              text: 'Voltar à visão geral',
              attrs: { href: overviewAddress(organization.id) },
            }),
          ],
          headingLevel: 1,
        }),
      ]),
    ]),
  );
}

/**
 * Decides which state the page starts in and draws it.
 *
 * The organization and the person's role in it come from the list read when the page opened, so
 * nothing is requested for an address that names no organization of this person, for a suspended
 * one, or for a role that could only be refused.
 *
 * @param {import('../../shared/components/app-page.js').AppPage} page the session and the person's
 *   organizations
 * @param {string | null} organizationId the identifier in the address, already checked for form
 * @returns {void}
 */
function start(page, organizationId) {
  const organization = page.organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  if (!canListMembers(organization.role)) {
    showNoPermission(organization);
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showPeople({ session: page.session, organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({ header, content, organizationId, navigation, section: 'members' });
if (page) {
  start(page, organizationId);
}
