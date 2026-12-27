/**
 * Errors of the backend-for-frontend as the interface sees them.
 *
 * The API answers every failure with a Problem Details document (RFC 9457, docs/api/
 * ERROR_CATALOG.md): `status`, a stable `code`, a human `detail` and a `correlationId`. This module
 * turns that document, or the absence of any answer, into one error type, so a screen branches on
 * `status` and `code` and never on text.
 *
 * Nothing here is shown to the person as is: `detail` is written for integrators, in the API's
 * language. The wording for people comes from error-messages.js. Two values of an answer do reach
 * the screen, each in a form checked here first: `correlationId`, which the person gives to
 * support, only in the format the backend issues; and the wait of `Retry-After`, only as a
 * number of seconds.
 */

/** Code used when the request never got an answer (offline, DNS, connection reset). */
export const NETWORK_ERROR_CODE = 'client.network_unreachable';

/** Code used when no answer arrived within the time the client is willing to wait. */
export const TIMEOUT_ERROR_CODE = 'client.request_timeout';

/**
 * Code used when the answer is not what the contract promises: an error that is not a Problem
 * Details document, or a success whose body is not readable JSON.
 */
export const UNEXPECTED_RESPONSE_CODE = 'client.unexpected_response';

/**
 * Code used when the application refused a request whose answer has no body by definition (a
 * `HEAD`): the status is the application's, and the code that would say more was not sent. The
 * wording is then chosen by the status alone.
 */
export const BODILESS_REFUSAL_CODE = 'client.refusal_without_body';

/**
 * Code of the application's own "unavailable, try again" (`503`). The contract states for every
 * operation that nothing was changed when it answers this (openapi/nexus-api.yaml,
 * docs/api/ERROR_CATALOG.md): the transaction could not be opened or was rolled back.
 *
 * Known gap, on the server side: a connection lost while the transaction commits is answered
 * with this same code, and a change may then have been stored (risk R-19 in
 * docs/PROJECT_CHECKLIST.md). The interface follows the contract; the correction belongs to the
 * backend.
 */
export const DEPENDENCY_UNAVAILABLE_CODE = 'platform.dependency_unavailable';

/**
 * A correlation id as the backend issues and accepts it (docs/api/ERROR_CATALOG.md, section 6).
 * The value is shown to the person as the support code, so anything else an intermediary may have
 * put in its place is not passed on.
 */
const CORRELATION_ID = /^[A-Za-z0-9][A-Za-z0-9._-]{7,63}$/;

/**
 * The correlation id of an answer, when it is one.
 *
 * @param {unknown} value what the header or the problem document carried
 * @returns {string | null} the identifier, or null when absent or not in the backend's format
 */
function correlationIdOf(value) {
  return typeof value === 'string' && CORRELATION_ID.test(value) ? value : null;
}

/** A failed call to the backend. */
export class ApiError extends Error {
  /**
   * @param {object} problem
   * @param {number} problem.status HTTP status, or 0 when there was no answer
   * @param {string} problem.code stable code of the catalog, or one of the `client.*` codes above
   * @param {string} [problem.detail] description for integrators; not a message for the screen
   * @param {string | null} [problem.correlationId] identifier of the request in the server logs
   * @param {Array<object>} [problem.details] per-field validation errors, when the API sends them
   * @param {number | null} [problem.retryAfterSeconds] wait asked by the server (`Retry-After`)
   * @param {boolean} [problem.write] whether the failed request was meant to change state
   */
  constructor({
    status,
    code,
    detail = '',
    correlationId = null,
    details = [],
    retryAfterSeconds = null,
    write = false,
  }) {
    super(`${status} ${code}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.correlationId = correlationId;
    this.details = details;
    this.retryAfterSeconds = retryAfterSeconds;
    /**
     * True when a state-changing request ended without a verdict: it may or may not have been
     * carried out. A refusal (4xx) is a verdict, the request did nothing, and so is the
     * application's own `503`, which the contract defines as "nothing was changed". No answer at
     * all, any other server failure (a `500`, or a `503` written by something in front of the
     * application) and a success that could not be read are not: the change may be saved.
     * Screens must then tell the person to check before repeating, and never repeat by themselves.
     */
    this.outcomeUnknown =
      write &&
      (status === 0 ||
        (status >= 500 && !(status === 503 && code === DEPENDENCY_UNAVAILABLE_CODE)) ||
        (status >= 200 && status < 300));
    /**
     * True when this `401` was handed to a listener of the page (`onSessionLost` in
     * http-client.js): the page as a whole is telling the person that the session ended, and a
     * component must not say the same thing a second time. False means nobody else will.
     */
    this.sessionLossAnnounced = false;
  }
}

/**
 * The wait the server asked for, from the `Retry-After` header.
 *
 * The API sends whole seconds, never less than one (docs/security/RATE_LIMITING.md). The other
 * form HTTP allows, a date, is not used by this API; it and anything else unreadable count as no
 * indication, and the screen then asks for "a moment" instead of naming a number it cannot trust.
 *
 * @param {Response} response the refused response
 * @returns {number | null} seconds to wait, or null when the header is absent or unreadable
 */
function retryAfterSeconds(response) {
  const value = response.headers.get('Retry-After');
  if (value === null || !/^\d{1,5}$/.test(value.trim())) {
    return null;
  }
  const seconds = Number(value.trim());
  return seconds > 0 ? seconds : null;
}

/**
 * Whether an error is a session that ended and that the page is already announcing.
 *
 * A component asks this before saying anything about a failure: the person must hear that the
 * session ended once, from the page when it watches the session (session-recovery.js), from the
 * component when nobody else will.
 *
 * @param {unknown} error what a call of the API threw
 * @returns {boolean}
 */
export function isAnnouncedSessionLoss(error) {
  return error instanceof ApiError && error.sessionLossAnnounced;
}

/**
 * Builds the error of a response whose status is not a success.
 *
 * The body is read as JSON only when the server says it is a Problem Details document; anything
 * else (an HTML page from a proxy, an empty body) becomes `client.unexpected_response` with the
 * real status, and the correlation id is still taken from the header when present.
 *
 * A refused `HEAD` is the exception: it carries the headers of the refusal and, by definition,
 * no body. When those headers say the application answered, the status is trusted and the error
 * gets `client.refusal_without_body`; reading it as an unexpected answer would describe a plain
 * "not found" as a failure of the service.
 *
 * @param {Response} response a response with `ok === false`
 * @param {object} [request]
 * @param {boolean} [request.write] whether the request was meant to change state
 * @param {boolean} [request.bodiless] whether the answer has no body by definition (`HEAD`)
 * @returns {Promise<ApiError>} never rejects: an unreadable body still produces an error object
 */
export async function toApiError(response, { write = false, bodiless = false } = {}) {
  const correlationId = correlationIdOf(response.headers.get('X-Correlation-Id'));
  const contentType = response.headers.get('Content-Type') ?? '';
  const common = { status: response.status, retryAfterSeconds: retryAfterSeconds(response), write };
  if (contentType.includes('application/problem+json')) {
    if (bodiless) {
      return new ApiError({ ...common, code: BODILESS_REFUSAL_CODE, correlationId });
    }
    try {
      const problem = await response.json();
      return new ApiError({
        ...common,
        code: typeof problem.code === 'string' ? problem.code : UNEXPECTED_RESPONSE_CODE,
        detail: typeof problem.detail === 'string' ? problem.detail : '',
        correlationId: correlationIdOf(problem.correlationId) ?? correlationId,
        details: Array.isArray(problem.details) ? problem.details : [],
      });
    } catch {
      // Falls through: a body that claims to be a problem document and is not valid JSON.
    }
  }
  return new ApiError({ ...common, code: UNEXPECTED_RESPONSE_CODE, correlationId });
}

/**
 * The error of a success whose body cannot be read as JSON: the page of a proxy answering in the
 * application's place, a body cut on the way, or a document without what the contract promises.
 * The caller asked for data and got none, so this is a failure like any other, with the status
 * the server really sent.
 *
 * @param {Response} response a response with `ok === true` whose body was not what was promised
 * @param {object} [request]
 * @param {boolean} [request.write] whether the request was meant to change state
 * @returns {ApiError} the real status and the `client.unexpected_response` code
 */
export function unreadableBodyError(response, { write = false } = {}) {
  return new ApiError({
    status: response.status,
    code: UNEXPECTED_RESPONSE_CODE,
    correlationId: correlationIdOf(response.headers.get('X-Correlation-Id')),
    write,
  });
}

/**
 * The error of a request that got no answer at all.
 *
 * @param {object} [request]
 * @param {boolean} [request.write] whether the request was meant to change state
 * @returns {ApiError} status 0 and the `client.network_unreachable` code
 */
export function networkError({ write = false } = {}) {
  return new ApiError({ status: 0, code: NETWORK_ERROR_CODE, write });
}

/**
 * The error of a request the client stopped waiting for.
 *
 * @param {object} [request]
 * @param {boolean} [request.write] whether the request was meant to change state
 * @returns {ApiError} status 0 and the `client.request_timeout` code
 */
export function timeoutError({ write = false } = {}) {
  return new ApiError({ status: 0, code: TIMEOUT_ERROR_CODE, write });
}
