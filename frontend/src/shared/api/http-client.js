/**
 * The one HTTP client of the interface: every call to the backend goes through this module, so the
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
 *   Details document, with something else, with a success that cannot be read, too late or not at
 *   all. The one exception is a request the caller cancelled, which ends with the caller's own
 *   cancellation.
 * - Nothing is repeated behind the caller's back, with a single exception that cannot run a
 *   change twice (see {@link CSRF_REJECTED_CODE}). A change that ended without a verdict is
 *   reported as such (`ApiError.outcomeUnknown`) and repeating it is a decision of the person.
 * - A request waits a bounded time ({@link DEFAULT_TIMEOUT_MS}), so a screen never stays loading
 *   forever behind a connection that stopped answering.
 * - A lost session (`401`) is announced to whoever registered with {@link onSessionLost}, once
 *   per failed request, besides being thrown to the caller.
 */
import { CSRF_HEADER, readCsrfToken } from './csrf.js';
import {
  ApiError,
  networkError,
  timeoutError,
  toApiError,
  unreadableBodyError,
} from './problem.js';
import { anySignal } from '../utils/cancellation.js';

/** Base path of the browser API of the backend-for-frontend. */
export const API_BASE_PATH = '/app/api/v1';

/**
 * How long a request waits for its answer. The server gives up on its own work much earlier (the
 * database statement limit is 8 s and a connection is awaited for 3 s), so an answer that takes
 * longer than this is not coming: the wait only exists for the connection that hangs in silence.
 */
export const DEFAULT_TIMEOUT_MS = 30_000;

const SAFE_METHODS = new Set(['GET', 'HEAD']);

/**
 * The one refusal after which the same request is sent a second time.
 *
 * The backend checks the CSRF token in a filter, before any controller: a request refused with
 * this code was not carried out, so sending it again cannot apply a change twice. It happens when
 * the token cookie changed between being read and the request arriving (a sign-in or a sign-out
 * in another tab). The session is read again, which issues the current token, and the request is
 * repeated once (docs/api/ERROR_CATALOG.md, `auth.csrf_rejected`).
 */
const CSRF_REJECTED_CODE = 'auth.csrf_rejected';

/** Format the API accepts for `Idempotency-Key` (openapi/nexus-api.yaml). */
const IDEMPOTENCY_KEY = /^[A-Za-z0-9_-]{16,128}$/;

/**
 * A strong entity tag as RFC 9110 writes it: quoted, not prefixed by `W/`. The API answers `428`
 * to `*` and `412` to a weak tag (docs/api/CONDITIONAL_REQUESTS.md), so neither is ever sent.
 */
const STRONG_ENTITY_TAG = /^"[\x21\x23-\x7e\x80-\xff]*"$/;

/**
 * @typedef {object} RequestOptions
 * @property {string} [method] HTTP method; defaults to GET
 * @property {unknown} [body] value sent as JSON; omitted when undefined
 * @property {Record<string, string>} [headers] additional request headers
 * @property {AbortSignal} [signal] cancels the request when aborted
 * @property {string} [ifMatch] the `ETag` of the version being changed, exactly as it was
 *   received; required by every change of a versioned resource, which the API otherwise refuses
 *   with `428`
 * @property {string} [idempotencyKey] key of the person's intent (idempotency.js); the API then
 *   carries a repeated request out only once
 * @property {number} [timeoutMs] how long to wait for the answer; defaults to
 *   {@link DEFAULT_TIMEOUT_MS}
 * @property {boolean} [announceSessionLoss] false for the calls whose `401` is an expected
 *   answer and not a session lost in the middle of the work; defaults to true
 */

/** @type {Set<(error: ApiError) => void>} */
const sessionLossListeners = new Set();

/**
 * Registers who is told when a request finds no session.
 *
 * A session ends by its time limits while a page is open. The request that discovers it fails
 * with `401` like any other error, and the listener is what turns that into the one reaction of
 * the whole page (session-recovery.js) instead of a different message in each screen.
 *
 * @param {(error: ApiError) => void} listener called with the `401` error of each failed request
 * @returns {() => void} removes the listener
 */
export function onSessionLost(listener) {
  sessionLossListeners.add(listener);
  return () => {
    sessionLossListeners.delete(listener);
  };
}

/**
 * Sends one request to a path of this application.
 *
 * @param {string} path absolute path on this origin, for instance `/app/logout`
 * @param {RequestOptions} [options]
 * @returns {Promise<unknown>} the parsed JSON body, or null when the answer has no content
 * @throws {ApiError} on any status outside 2xx, on a success whose body is not readable JSON,
 *   when no answer arrives and when it takes longer than the timeout
 * @throws {unknown} the reason of `signal` (an `AbortError` by default) when the caller cancels
 * @throws {TypeError} when `path` is not a path of this origin, or a header option is malformed
 */
export async function send(path, options) {
  return (await exchange(path, options)).data;
}

/**
 * Sends one request to the browser API.
 *
 * @param {string} resource path under the API base, starting with `/`, for instance `/session`
 * @param {RequestOptions} [options]
 * @returns {Promise<unknown>} the parsed JSON body, or null when the answer has no content
 * @throws {ApiError} see {@link send}
 */
export function request(resource, options) {
  return send(`${API_BASE_PATH}${resource}`, options);
}

/**
 * Sends one request to the browser API for a resource that carries a version.
 *
 * Several people can change the same organization, project or task. A read returns the version it
 * saw as an `ETag`, and a change must name that version in `ifMatch`: when somebody else changed
 * the resource in between, the API refuses with `412` instead of overwriting their work. The tag
 * is kept exactly as received, next to the value it describes, and never built or edited here.
 *
 * @template T
 * @param {string} resource path under the API base, starting with `/`
 * @param {RequestOptions} [options]
 * @returns {Promise<{ value: T, etag: string }>} the body and the tag of the version it describes
 * @throws {ApiError} see {@link send}; also `client.unexpected_response` when the answer carries
 *   no strong `ETag`, because the next change could then never be accepted
 */
export async function requestVersioned(resource, options) {
  const { data, etag } = await exchange(`${API_BASE_PATH}${resource}`, options, {
    versioned: true,
  });
  return { value: /** @type {T} */ (data), etag: /** @type {string} */ (etag) };
}

/**
 * Appends query parameters to a resource path.
 *
 * Values are encoded by `URLSearchParams`, never concatenated, so a search term or a cursor cannot
 * add a parameter of its own or change the path. Absent values (`undefined`, `null`, empty string)
 * are left out: for the API, an absent filter and an empty one are different requests.
 *
 * @param {string} resource path under the API base, without a query string
 * @param {Record<string, string | number | boolean | null | undefined>} parameters
 * @returns {string} the resource followed by its query string, when any parameter is present
 */
export function withQuery(resource, parameters) {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries(parameters)) {
    if (value !== undefined && value !== null && value !== '') {
      query.set(name, String(value));
    }
  }
  const text = query.toString();
  return text ? `${resource}?${text}` : resource;
}

/**
 * Validates the request, sends it and applies the two reactions that belong to every call: the
 * single repetition after a CSRF refusal and the announcement of a lost session.
 *
 * @param {string} path absolute path on this origin
 * @param {RequestOptions} [options]
 * @param {object} [expectation]
 * @param {boolean} [expectation.versioned] the answer must carry a strong `ETag`
 * @returns {Promise<{ data: unknown, etag: string | null }>}
 */
async function exchange(path, options = {}, { versioned = false } = {}) {
  const {
    method: givenMethod = 'GET',
    body,
    headers = {},
    signal,
    ifMatch,
    idempotencyKey,
    timeoutMs = DEFAULT_TIMEOUT_MS,
    announceSessionLoss = true,
  } = options;
  if (!isPathOfThisOrigin(path)) {
    throw new TypeError('The HTTP client only calls paths of this origin');
  }
  // Cancelled before being sent: nothing leaves the browser, not even the read for a CSRF token.
  signal?.throwIfAborted();
  // `fetch` only normalizes the case of some methods; `patch` would be sent as written and refused.
  const method = givenMethod.toUpperCase();
  const write = !SAFE_METHODS.has(method);

  const requestHeaders = { Accept: 'application/json', ...headers };
  if (body !== undefined) {
    requestHeaders['Content-Type'] = 'application/json';
  }
  if (ifMatch !== undefined) {
    if (!write || typeof ifMatch !== 'string' || !STRONG_ENTITY_TAG.test(ifMatch)) {
      throw new TypeError(
        'ifMatch takes the ETag of a read, unchanged, on a state-changing request',
      );
    }
    requestHeaders['If-Match'] = ifMatch;
  }
  if (idempotencyKey !== undefined) {
    if (!write || typeof idempotencyKey !== 'string' || !IDEMPOTENCY_KEY.test(idempotencyKey)) {
      throw new TypeError(
        'idempotencyKey takes a key of idempotency.js on a state-changing request',
      );
    }
    requestHeaders['Idempotency-Key'] = idempotencyKey;
  }

  const prepared = {
    method,
    write,
    headers: requestHeaders,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
    timeoutMs,
    versioned,
  };
  try {
    try {
      return await attempt(path, prepared, { renewCsrfToken: false });
    } catch (error) {
      if (!(write && error instanceof ApiError && error.code === CSRF_REJECTED_CODE)) {
        throw error;
      }
      // Refused before any controller ran, so this is still the first time the change is tried.
      return await attempt(path, prepared, { renewCsrfToken: true });
    }
  } catch (error) {
    if (announceSessionLoss && error instanceof ApiError && error.status === 401) {
      for (const listener of sessionLossListeners) {
        listener(error);
      }
      // Lets a component know whether the page is already reacting, so the person is told once:
      // by the page when it listens, by the component when nobody does.
      error.sessionLossAnnounced = sessionLossListeners.size > 0;
    }
    throw error;
  }
}

/**
 * Sends the prepared request once and reads its answer, within the time limit.
 *
 * The order matters: the timer starts before the CSRF token is obtained, because obtaining it may
 * itself be a request, and it is only cleared after the body was read, because a body can stall
 * as well as headers can.
 *
 * @param {string} path absolute path on this origin
 * @param {object} prepared the validated request (see {@link exchange})
 * @param {object} csrf
 * @param {boolean} csrf.renewCsrfToken read the session again before sending, even when a token
 *   is present: the previous one was just refused
 * @returns {Promise<{ data: unknown, etag: string | null }>}
 */
async function attempt(path, prepared, { renewCsrfToken }) {
  const { method, write, headers, body, signal, timeoutMs, versioned } = prepared;
  const timeout = new AbortController();
  const timer = setTimeout(() => timeout.abort(), timeoutMs);
  const linked = anySignal([signal, timeout.signal]);

  /**
   * What ended the wait, if something did. The caller's cancellation comes first: whoever
   * cancelled is not interested in learning that the request would also have timed out.
   */
  const interruption = () => {
    if (signal?.aborted) {
      return signal.reason;
    }
    return timeout.signal.aborted ? timeoutError({ write }) : null;
  };

  try {
    const requestHeaders = { ...headers };
    if (write) {
      const token = await csrfToken({ renew: renewCsrfToken, signal: linked.signal });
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
        body,
        signal: linked.signal,
      });
    } catch {
      throw interruption() ?? networkError({ write });
    }

    if (!response.ok) {
      const error = await toApiError(response, { write, bodiless: method === 'HEAD' });
      // A request cancelled while its error was being read was cancelled, not refused.
      if (signal?.aborted) {
        throw signal.reason;
      }
      throw error;
    }

    const etag = response.headers.get('ETag');
    if (versioned && !(etag !== null && STRONG_ENTITY_TAG.test(etag))) {
      throw unreadableBodyError(response, { write });
    }
    // `HEAD` asks for the headers only: its answer never has a body to read.
    if (
      method === 'HEAD' ||
      response.status === 204 ||
      response.headers.get('Content-Length') === '0'
    ) {
      return { data: null, etag };
    }
    try {
      return { data: await response.json(), etag };
    } catch {
      // The body is read after the headers, so a cancellation or the timeout can still arrive here.
      throw interruption() ?? unreadableBodyError(response, { write });
    }
  } finally {
    clearTimeout(timer);
    linked.release();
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
 * The CSRF token for a state-changing request.
 *
 * The backend issues the cookie on its first answer to this browser. A page that changes state
 * before reading anything has no cookie yet, so one harmless read is made first; its outcome does
 * not matter (signed out, it answers 401 and still issues the token). The same read is made when
 * the token was just refused, to receive the current one. If the token is still missing the
 * request goes without it and the backend refuses it (`403 auth.csrf_rejected`), which the caller
 * sees as any other error.
 *
 * @param {object} options
 * @param {boolean} options.renew read the session even when a token is present
 * @param {AbortSignal} options.signal the cancellation and the time limit of the request
 * @returns {Promise<string | null>} the token, or null when the backend issued none
 */
async function csrfToken({ renew, signal }) {
  const present = readCsrfToken();
  if (present && !renew) {
    return present;
  }
  try {
    await fetch(`${API_BASE_PATH}/session`, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
      signal,
    });
  } catch {
    // Offline or cancelled: the state-changing request that follows fails for the same reason.
  }
  return readCsrfToken();
}
