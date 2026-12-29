/**
 * What a page of an organization shows to somebody whose role does not open it.
 *
 * The navigation does not offer the page to that role, so this is who typed the address, followed
 * a link somebody sent, or had the role changed. It is said plainly: whose page it is, which role
 * the person has, and the way back. It is not a failure, and nothing is asked of the API to find
 * it out; the backend would refuse the request with the role in force at that moment.
 */
import { Lock } from 'lucide';
import { overviewAddress } from '../utils/app-routes.js';
import { el } from '../utils/dom.js';
import { describeRole } from '../utils/roles.js';
import { emptyState } from './empty-state.js';

/**
 * Creates the state.
 *
 * @param {object} options
 * @param {import('../api/organizations-api.js').MyOrganization} options.organization the
 *   organization on screen, with the person's role in it
 * @param {string} options.title what the role does not open; the main heading of the page
 * @param {string} options.whoHas who the page is for, in a sentence
 * @returns {HTMLElement}
 */
export function roleWithoutAccess({ organization, title, whoHas }) {
  return el('div', { className: 'card' }, [
    el('div', { className: 'card-body' }, [
      emptyState({
        iconNode: Lock,
        title,
        description: `${whoHas} Seu papel aqui é ${describeRole(organization.role).label}.`,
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
  ]);
}
