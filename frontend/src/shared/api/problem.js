/**
 * Errors of the backend-for-frontend as the interface sees them.
 *
 * The API answers every failure with a Problem Details document (RFC 9457, docs/api/
 * ERROR_CATALOG.md): `status`, a stable `code`, a human `detail` and a `correlationId`. This module
 * turns that document, or the absence of any answer, into one error type, so a screen branches on
 * `status` and `code` and never on text.
 *
 * Nothing here is shown to the person as is: `detail` is written for integrators, in the API's
 * language. Screens choose their own message per `code` and offer `correlationId` for support.
 */

/** Code used when the request never got an answer (offline, DNS, connection reset). */
export const NETWORK_ERROR_CODE = 'client.network_unreachable';

/**
 * Code used when the answer is not what the contract promises: an error that is not a Problem
 * Details document, or a success whose body is not readable JSON.
 */
export const UNEXPECTED_RESPONSE_CODE = 'client.unexpected_response';

/** A failed call to the backend. */
export class ApiError extends Error {
  /**
   * @param {object} problem
   * @param {number} problem.status HTTP status, or 0 when there was no answer
   * @param {string} problem.code stable code of the catalog, or one of the `client.*` codes above
   * @param {string} [problem.detail] description for integrators; not a message for the screen
   * @param {string | null} [problem.correlationId] identifier of the request in the server logs
   * @param {Array<object>} [problem.details] per-field validation errors, when the API sends them
   */
  constructor({ status, code, detail = '', correlationId = null, details = [] }) {
    super(`${status} ${code}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.correlationId = correlationId;
    this.details = details;
  }
}

/**
 * Builds the error of a response whose status is not a success.
 *
 * The body is read as JSON only when the server says it is a Problem Details document; anything
 * else (an HTML page from a proxy, an empty body) becomes `client.unexpected_response` with the
 * real status, and the correlation id is still taken from the header when present.
 *
 * @param {Response} response a response with `ok === false`
 * @returns {Promise<ApiError>} never rejects: an unreadable body still produces an error object
 */
export async function toApiError(response) {
  const correlationId = response.headers.get('X-Correlation-Id');
  const contentType = response.headers.get('Content-Type') ?? '';
  if (contentType.includes('application/problem+json')) {
    try {
      const problem = await response.json();
      return new ApiError({
        status: response.status,
        code: typeof problem.code === 'string' ? problem.code : UNEXPECTED_RESPONSE_CODE,
        detail: typeof problem.detail === 'string' ? problem.detail : '',
        correlationId:
          typeof problem.correlationId === 'string' ? problem.correlationId : correlationId,
        details: Array.isArray(problem.details) ? problem.details : [],
      });
    } catch {
      // Falls through: a body that claims to be a problem document and is not valid JSON.
    }
  }
  return new ApiError({ status: response.status, code: UNEXPECTED_RESPONSE_CODE, correlationId });
}

/**
 * The error of a success whose body cannot be read as JSON: the page of a proxy answering in the
 * application's place, or a body cut on the way. The caller asked for data and got none, so this is
 * a failure like any other, with the status the server really sent.
 *
 * @param {Response} response a response with `ok === true` whose body was not valid JSON
 * @returns {ApiError} the real status and the `client.unexpected_response` code
 */
export function unreadableBodyError(response) {
  return new ApiError({
    status: response.status,
    code: UNEXPECTED_RESPONSE_CODE,
    correlationId: response.headers.get('X-Correlation-Id'),
  });
}

/**
 * The error of a request that got no answer at all.
 *
 * @returns {ApiError} status 0 and the `client.network_unreachable` code
 */
export function networkError() {
  return new ApiError({ status: 0, code: NETWORK_ERROR_CODE });
}
