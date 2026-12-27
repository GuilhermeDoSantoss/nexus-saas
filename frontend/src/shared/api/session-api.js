/**
 * Browser session: who is signed in, how to sign in and how to sign out.
 *
 * Sign-in is a navigation, not a call: the browser goes to the backend, which redirects to the
 * identity provider (OpenID Connect, authorization code with PKCE) and establishes the session
 * when the person comes back. The interface never sees a password, a code or a token. That
 * navigation is a plain link in the entry page (index.html), so it works before any script runs;
 * the only script that needs its address is the one that offers a new sign-in to a person whose
 * session ended in the middle of the work (session-recovery.js).
 *
 * Backend contract: `GET /app/api/v1/session`, `POST /app/logout` and the navigation
 * `GET /oauth2/authorization/keycloak` (openapi/nexus-api.yaml, docs/security/BROWSER_SESSION.md).
 */
import { request, send } from './http-client.js';
import { ApiError } from './problem.js';

/** Page a signed-in person lands on (the backend redirects here after a sign-in). */
export const HOME_PATH = '/home';

/** Public entry page, shown to whoever has no session. */
export const ENTRY_PATH = '/';

/** Navigation that starts a sign-in at the backend; the same address the entry page links to. */
export const SIGN_IN_PATH = '/oauth2/authorization/keycloak';

const SIGN_OUT_PATH = '/app/logout';

/**
 * @typedef {object} Session
 * @property {string} identityId platform identity of the signed-in person
 * @property {string | null} displayName the person's name as the platform recorded it at this
 *   sign-in, or null when the identity provider informed none; data, always written as text
 * @property {boolean} firstAccess true when this sign-in registered the identity
 * @property {string} identityProviderLogoutUrl address that also ends the provider's session
 */

/**
 * @typedef {{ signedIn: true, session: Session } | { signedIn: false, expired: boolean }} SessionState
 */

/** Code the backend answers when a session existed and reached its idle or absolute limit. */
const SESSION_EXPIRED_CODE = 'auth.session_expired';

/**
 * Reads the current session.
 *
 * "Not signed in" is an expected state of this call, not a failure, so `401` is answered as a
 * state and the caller decides what a signed-out visitor sees. `expired` tells a session that
 * ended (the person was working and should be told why they must sign in again) from a visitor
 * who never signed in. Every other error is thrown.
 *
 * @param {object} [options]
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<SessionState>} the session, or the reason there is none
 * @throws {ApiError} on any failure other than `401`
 */
export async function readSession({ signal } = {}) {
  try {
    const session = /** @type {Session} */ (
      // `401` is one of the two answers this call exists to give, not a session lost mid-work.
      await request('/session', { signal, announceSessionLoss: false })
    );
    return { signedIn: true, session };
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return { signedIn: false, expired: error.code === SESSION_EXPIRED_CODE };
    }
    throw error;
  }
}

/**
 * Ends the local session.
 *
 * The backend invalidates the session and deletes its cookie. The identity provider keeps its own
 * session (single sign-on); ending that one is a navigation to {@link Session}'s
 * `identityProviderLogoutUrl`, which the caller performs after this resolves.
 *
 * A session that already expired counts as signed out: the goal of the call is reached, so `401`
 * is not reported as an error.
 *
 * @returns {Promise<void>}
 * @throws {ApiError} when the backend refuses or cannot be reached
 */
export async function signOut() {
  try {
    await send(SIGN_OUT_PATH, { method: 'POST', announceSessionLoss: false });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return;
    }
    throw error;
  }
}

/**
 * The address the browser may be sent to in order to end the identity provider's session.
 *
 * The value comes from the backend, but a navigation target is still checked before use: only an
 * `http(s)` address is accepted, so a response tampered with on the way cannot turn the sign-out
 * button into a `javascript:` or `data:` navigation. Anything else falls back to the entry page.
 *
 * @param {Session | null} session the session read before signing out
 * @returns {string} an absolute `http(s)` address, or the path of the entry page
 */
export function providerSignOutTarget(session) {
  try {
    const target = new URL(session?.identityProviderLogoutUrl ?? '');
    return target.protocol === 'https:' || target.protocol === 'http:' ? target.href : ENTRY_PATH;
  } catch {
    return ENTRY_PATH;
  }
}
