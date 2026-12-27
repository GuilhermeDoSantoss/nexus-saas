/**
 * The one HTTP client of the interface: every call to the backend goes through `send`, so the
 * rules below hold for all screens and cannot be forgotten in one of them.
 *
 * - Same origin only. The destination is always a path of this application; the browser attaches
 *   the session cookie because the request is same-origin (`credentials: 'same-origin'`), and no
 *   call ever goes to the identity provider or to another host.
 * - No token is read, stored or sent by this code. The session lives in an `HttpOnly` cookie the
 *   script cannot see, and nothing is ever written to `localStorage` or `sessionStorage`.
 * - Every state-changing request carries the CSRF token (see csrf.js). GET and HEAD do not: they
 *   change nothing, and sending the token on them would only spread it.
 * - A failure is always an `ApiError` (problem.js), whether the server answered with a Problem
 *   Details document, with something else, with a success that cannot be read, or not at all. The
 *   one exception is a request the caller cancelled, which surfaces as the abort it is.
 *
 * This is the foundation of the client. Cancellation, conditional requests (`If-Match`),
 * idempotency keys and session recovery are added on top of `send` by the screens that need them.
 */
import { CSRF_HEADER, readCsrfToken } from './csrf.js';
import { networkError, toApiError, unreadableBodyError } from './problem.js';

/** Base path of the browser API of the backend-for-frontend. */
export const API_BASE_PATH = '/app/api/v1';

const SAFE_METHODS = new Set(['GET', 'HEAD']);

/**
 * Sends one request to a path of this application.
 *
 * @param {string} path absolute path on this origin, for instance `/app/api/v1/session`
 * @param {object} [options]
 * @param {string} [options.method] HTTP method; defaults to GET
 * @param {unknown} [options.body] value sent as JSON; omitted when undefined
 * @param {Record<string, string>} [options.headers] additional request headers
 * @param {AbortSignal} [options.signal] cancels the request when aborted
 * @returns {Promise<unknown>} the parsed JSON body, or null when the answer has no content
 * @throws {ApiError} on any status outside 2xx, on a success whose body is not readable JSON and
 *   when no answer arrives
 * @throws {DOMException} named `AbortError`, when `signal` cancels the request
 * @throws {TypeError} when `path` is not a path of this origin
 */
export async function send(path, { method = 'GET', body, headers = {}, signal } = {}) {
  if (!isPathOfThisOrigin(path)) {
    throw new TypeError('The HTTP client only calls paths of this origin');
  }
  const requestHeaders = { Accept: 'application/json', ...headers };
  if (body !== undefined) {
    requestHeaders['Content-Type'] = 'application/json';
  }
  if (!SAFE_METHODS.has(method)) {
    const token = await csrfToken();
    if (token) {
      requestHeaders[CSRF_HEADER] = token;
    }
  }

  let response;
  try {
    response = await fetch(path, {
      method,
      credentials: 'same-origin',
      headers: requestHeaders,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal,
    });
  } catch (cause) {
    // A cancelled request is not a failure of the network: let the caller see the abort.
    if (isAbort(cause)) {
      throw cause;
    }
    throw networkError();
  }

  if (!response.ok) {
    throw await toApiError(response);
  }
  if (response.status === 204 || response.headers.get('Content-Length') === '0') {
    return null;
  }
  try {
    return await response.json();
  } catch (cause) {
    // The body is read after the headers, so a cancellation can still arrive here.
    if (isAbort(cause)) {
      throw cause;
    }
    throw unreadableBodyError(response);
  }
}

/**
 * Whether a destination is a path of this application.
 *
 * The answer comes from resolving the value the way the browser will, not from its spelling:
 * `//host`, `/\host` and a path with a tab or a line break after the first slash all start with a
 * slash and all resolve to another host, where a state-changing request would carry the CSRF token.
 *
 * @param {string} path the destination given to {@link send}
 * @returns {boolean} true when the request stays on the origin of the page
 */
function isPathOfThisOrigin(path) {
  if (typeof path !== 'string' || !path.startsWith('/')) {
    return false;
  }
  try {
    return new URL(path, window.location.href).origin === window.location.origin;
  } catch {
    return false;
  }
}

/**
 * Whether a failure is the cancellation asked for through an `AbortSignal`.
 *
 * @param {unknown} cause what `fetch` or the reading of the body threw
 * @returns {boolean} true for an `AbortError`
 */
function isAbort(cause) {
  return cause instanceof DOMException && cause.name === 'AbortError';
}

/**
 * Sends one request to the browser API.
 *
 * @param {string} resource path under the API base, starting with `/`, for instance `/session`
 * @param {Parameters<typeof send>[1]} [options] see {@link send}
 * @returns {Promise<unknown>} the parsed JSON body, or null when the answer has no content
 * @throws {ApiError} on any status outside 2xx and when no answer arrives
 */
export function request(resource, options) {
  return send(`${API_BASE_PATH}${resource}`, options);
}

/**
 * The CSRF token for a state-changing request.
 *
 * The backend issues the cookie on its first answer to this browser. A page that changes state
 * before reading anything has no cookie yet, so one harmless read is made first; its outcome does
 * not matter (signed out, it answers 401 and still issues the token). If the token is still
 * missing the request goes without it and the backend refuses it (`403 auth.csrf_rejected`),
 * which the caller sees as any other error.
 *
 * @returns {Promise<string | null>} the token, or null when the backend issued none
 */
async function csrfToken() {
  const present = readCsrfToken();
  if (present) {
    return present;
  }
  try {
    await fetch(`${API_BASE_PATH}/session`, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    });
  } catch {
    // Offline: the state-changing request that follows fails with the network error itself.
  }
  return readCsrfToken();
}
