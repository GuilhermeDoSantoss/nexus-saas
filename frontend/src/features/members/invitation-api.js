/**
 * Acceptance of an invitation by the signed-in person.
 *
 * Backend contract (openapi/nexus-api.yaml): `POST /app/api/v1/invitations/accept` with
 * `{ "token": "..." }`. It is deliberately a `POST` and never a `GET`: opening a link, or a mail
 * scanner following it, must not consume an invitation. The route names no organization; the
 * backend finds it from the token, and answers with the organization the person now belongs to.
 *
 * The backend accepts only when all of these hold, and answers a different code for each refusal
 * (docs/architecture/INVITATIONS.md): the person's e-mail is verified by the identity provider and
 * is the address invited; the invitation is pending and within its validity; the organization is
 * active; whoever invited may still grant that role; and the person is not already a member.
 */
import { request } from '../../shared/api/http-client.js';

/**
 * @typedef {object} AcceptedInvitation
 * @property {string} organizationId the organization the person now belongs to
 * @property {import('../../shared/utils/roles.js').RoleCode} role the role the invitation granted
 */

/**
 * Accepts an invitation.
 *
 * Not repeated by anything but the person: the request changes state, and an acceptance sent
 * twice is refused the second time (`409 invitation.not_pending`) because an invitation is used
 * once.
 *
 * @param {string} token the token of the invitation link
 * @returns {Promise<AcceptedInvitation>} the organization joined and the role granted
 * @throws {import('../../shared/api/problem.js').ApiError} `403 invitation.recipient_unverified`,
 *   `403 tenant.suspended`, `404 invitation.not_found`, or `409` with the reason in the code
 */
export function acceptInvitation(token) {
  return /** @type {Promise<AcceptedInvitation>} */ (
    request('/invitations/accept', { method: 'POST', body: { token } })
  );
}
