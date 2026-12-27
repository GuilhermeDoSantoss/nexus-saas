/**
 * CSRF token of the browser session.
 *
 * The session is a cookie the browser attaches by itself, so a page on another site could make the
 * browser send a state-changing request on the person's behalf. The backend closes that door by
 * requiring, on every such request, a token that only a script of this origin can read: it sets
 * the token in the `XSRF-TOKEN` cookie and expects the same value back in the `X-XSRF-TOKEN`
 * header (the names are the backend's, see HttpSecurityConfiguration).
 *
 * This cookie is the only one the interface reads. It is not a credential: it authenticates
 * nobody and is useless without the session cookie, which stays `HttpOnly` and out of reach of
 * JavaScript.
 */

/** Header in which the token is sent back. */
export const CSRF_HEADER = 'X-XSRF-TOKEN';

const CSRF_COOKIE = 'XSRF-TOKEN';

/**
 * Reads the token from the cookie.
 *
 * @param {string} [cookies] the cookie string to read; defaults to the document's
 * @returns {string | null} the token, or null when the backend has not issued one yet
 */
export function readCsrfToken(cookies = document.cookie) {
  for (const pair of cookies.split(';')) {
    const separator = pair.indexOf('=');
    if (separator > 0 && pair.slice(0, separator).trim() === CSRF_COOKIE) {
      return decodeURIComponent(pair.slice(separator + 1).trim());
    }
  }
  return null;
}
