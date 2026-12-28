/**
 * The token of an invitation, as it travels in the invitation link.
 *
 * An invitation link is `/invitation#token=<token>`. The token is in the fragment, the part of an
 * address a browser never sends to a server: it reaches no access log, no proxy, no trace and no
 * `Referer`, and the only place it is ever transmitted is the body of the request that accepts the
 * invitation. A token in the path or in the query string would be written to every one of those
 * places the moment the link was opened.
 *
 * The token is kept nowhere else. It stays in the address of the tab, which is why a reload keeps
 * it, and it is never written to web storage (the lint rules refuse that) or to a cookie.
 *
 * The same rule holds on the side that issues the invitation (invitation-list.js): the token
 * arrives once, in the answer to the creation, is turned into the link here and shown to the
 * person who invited, and is gone with the dialog that showed it.
 *
 * Holding the token is not enough to accept: the backend also requires that the signed-in person's
 * e-mail, verified by the identity provider, be the one the invitation was issued to
 * (docs/architecture/INVITATIONS.md). The form checked here is a courtesy that avoids a request
 * for a link that was cut in half; the backend is the authority.
 */

import { INVITATION_PATH } from '../../shared/utils/app-routes.js';

/** Parameter of the fragment that carries the token. */
const TOKEN_PARAMETER = 'token';

/** The form of a token: 43 URL-safe characters (32 random bytes in base64url, without padding). */
const TOKEN = /^[A-Za-z0-9_-]{43}$/;

/**
 * The invitation token in the current address.
 *
 * @param {string} [hash] the fragment of the address, with or without the leading `#`; defaults
 *   to the current one
 * @returns {string | null} the token, or null when the fragment carries none, more than one, or
 *   something that does not have the form of a token
 */
export function invitationTokenIn(hash = window.location.hash) {
  const values = new URLSearchParams(hash.replace(/^#/, '')).getAll(TOKEN_PARAMETER);
  return values.length === 1 && TOKEN.test(values[0]) ? values[0] : null;
}

/**
 * The link that carries an invitation to the person invited.
 *
 * Built only from something that has the form of a token: the value comes from a response and
 * ends up in an address somebody will open, and anything else must never be dressed as a link.
 *
 * @param {unknown} token the token of the invitation, as the creation answered it
 * @param {string} [origin] the origin of this application; defaults to the current one
 * @returns {string | null} the absolute link, with the token in the fragment, or null when the
 *   value does not have the form of a token
 */
export function invitationLink(token, origin = window.location.origin) {
  if (typeof token !== 'string' || !TOKEN.test(token)) {
    return null;
  }
  return `${origin}${INVITATION_PATH}#${new URLSearchParams({ [TOKEN_PARAMETER]: token })}`;
}
