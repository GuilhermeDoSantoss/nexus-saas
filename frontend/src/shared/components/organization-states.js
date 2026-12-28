/**
 * The two states every page of an organization shares when the organization itself cannot be
 * shown: it is suspended, or the address names none the person can see.
 *
 * One definition, so the wording is the same on every page and, above all, so that no page tells
 * "does not exist" from "is not yours": an identifier typed by hand must learn nothing.
 */
import { SearchX, TriangleAlert } from 'lucide';
import { el } from '../utils/dom.js';
import { organizationsLink } from './app-page.js';
import { emptyState } from './empty-state.js';
import { icon } from './icon.js';

/** Refusal of an organization that is suspended (docs/api/ERROR_CATALOG.md). */
export const SUSPENDED_CODE = 'tenant.suspended';

/** Refusal of an organization that is not there for whoever asks (no active membership). */
const NOT_FOUND_CODE = 'tenant.not_found';

/** Refusal of an identifier the backend does not take as one; shown exactly like "not found". */
const INVALID_IDENTIFIER_CODE = 'tenant.invalid_identifier';

/**
 * Whether a failed request says that the organization is not there for this person.
 *
 * Decided by the code and never by the status alone: under an organization, a `404` is also how
 * a member, an invitation or a project that is gone is refused, and none of those means that the
 * organization is. Taking any `404` for the organization would replace a whole page with "not
 * found" because one entry of a list was removed by somebody else.
 *
 * @param {unknown} error what the request threw
 * @returns {boolean} true for the refusal of the organization itself and for a refused identifier
 */
export function isOrganizationNotFound(error) {
  const { code } = /** @type {{ code?: unknown }} */ (error ?? {});
  return code === NOT_FOUND_CODE || code === INVALID_IDENTIFIER_CODE;
}

/**
 * The state of a suspended organization.
 *
 * The name comes from the person's own list, where a suspended organization still appears; the
 * refusal itself carries nothing about the organization.
 *
 * @param {import('../api/organizations-api.js').MyOrganization | undefined} listed the entry of
 *   the person's list for this organization, when there is one
 * @returns {Node[]} what the page shows, with its title as the main heading
 */
export function organizationSuspended(listed) {
  const title = listed ? `${listed.name} está suspensa` : 'Esta organização está suspensa';
  return [
    el('div', { className: 'alert alert-warning nx-alert', attrs: { role: 'alert' } }, [
      icon(TriangleAlert, { className: 'nx-alert__icon' }),
      el('div', { className: 'nx-alert__content' }, [
        el('h1', { className: 'alert-heading', text: title }),
        el('p', {
          text: 'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão. Nada pode ser consultado ou alterado até a reativação.',
        }),
        // Said so that it is true for every role: the owner reading this is "who administers" it,
        // and the one who can lift the suspension is the platform operator, not somebody in the
        // organization (docs/operations/runbooks/organization-suspension.md).
        el('p', {
          text: 'Só a equipe que opera o Nexus suspende e reativa uma organização: quem administra esta pode pedir a ela o motivo e a reativação.',
        }),
      ]),
    ]),
    el('div', { className: 'nx-error-state__actions' }, [organizationsLink()]),
  ];
}

/**
 * The state for an address that names no organization this person can see.
 *
 * @returns {Node[]} what the page shows, with its title as the main heading
 */
export function organizationNotFound() {
  return [
    el('div', { className: 'card' }, [
      el('div', { className: 'card-body' }, [
        emptyState({
          iconNode: SearchX,
          title: 'Não encontramos esta organização',
          description:
            'O endereço pode estar incompleto, ou você não participa dela. Se alguém convidou você, abra o link do convite.',
          actions: [organizationsLink()],
          headingLevel: 1,
        }),
      ]),
    ]),
  ];
}
