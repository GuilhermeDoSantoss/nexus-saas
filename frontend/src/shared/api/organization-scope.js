/**
 * Requests of one organization, and only of that organization.
 *
 * Every business resource lives under `/organizations/{tenantId}`. A screen never writes that
 * prefix itself: it receives a scope, created from an identifier the backend listed for the
 * signed-in person, and asks the scope for `/projects`, `/members` and so on. Two things follow.
 *
 * - The organization of a request is fixed when the scope is created. Nothing a screen does later
 *   (a selector that changed, a value typed in a form) can point an existing scope elsewhere.
 * - Leaving an organization closes its scope: every request still in flight is cancelled and no
 *   answer is delivered afterwards, not even one that had already arrived. The data of the
 *   organization the person left can therefore never be drawn into the one they are now looking at.
 *
 * None of this is access control. The backend resolves the organization of the route against the
 * person's active membership on every request (docs/architecture/TENANT_ACCESS_RESOLUTION.md);
 * the scope only keeps the interface from mixing what it was correctly given.
 */
import { API_BASE_PATH, request, requestVersioned } from './http-client.js';
import { anySignal, cancellation } from '../utils/cancellation.js';

/**
 * Canonical text form of a version 4 UUID, in either letter case: the form the backend accepts
 * for an organization identifier (TenantId). Anything else is refused here, before it becomes
 * part of a path.
 */
const ORGANIZATION_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Whether a resource, once the browser resolved it, is still a path of the organization.
 *
 * Judged on the resolved address and not on the spelling, as the HTTP client does for the origin:
 * `/../<another organization>/projects` starts with a slash and would be sent to the other
 * organization's path, and so would its percent-encoded and backslash variants. An identifier of
 * the API can never contain such a segment; refusing them keeps a defect elsewhere from turning
 * into a request to the wrong organization.
 *
 * @param {string} base path of the organization under the API base
 * @param {unknown} resource what the screen asked for
 * @returns {boolean} true for the organization itself (empty) or a path under it
 */
function staysInside(base, resource) {
  if (typeof resource !== 'string' || !(resource === '' || resource.startsWith('/'))) {
    return false;
  }
  const root = `${API_BASE_PATH}${base}`;
  try {
    const { pathname } = new URL(`${root}${resource}`, window.location.origin);
    return pathname === root || pathname.startsWith(`${root}/`);
  } catch {
    return false;
  }
}

/**
 * @typedef {object} OrganizationScope
 * @property {string} tenantId the organization every request of this scope addresses
 * @property {AbortSignal} signal aborted when the scope is closed; for work other than requests
 *   that must stop with it
 * @property {(resource: string, options?: import('./http-client.js').RequestOptions) => Promise<unknown>} request
 *   like `request` of the HTTP client, under the organization's path; `resource` is empty for
 *   the organization itself, or a path starting with `/` for what belongs to it
 * @property {(resource: string, options?: import('./http-client.js').RequestOptions) => Promise<{ value: unknown, etag: string }>} requestVersioned
 *   like `requestVersioned` of the HTTP client, under the organization's path
 * @property {() => void} close cancels what is in flight and refuses everything afterwards
 */

/**
 * Opens the scope of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @returns {OrganizationScope}
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function createOrganizationScope(tenantId) {
  if (typeof tenantId !== 'string' || !ORGANIZATION_ID.test(tenantId)) {
    throw new TypeError('An organization scope needs the identifier the backend listed');
  }
  const closing = new AbortController();
  const base = `/organizations/${tenantId}`;

  /**
   * Runs one call of the HTTP client inside the scope.
   *
   * The check after the answer is what makes the guarantee hold for an answer that arrived just
   * before the scope was closed: cancelling the request cannot take back a body already read.
   */
  async function within(call, resource, options = {}) {
    closing.signal.throwIfAborted();
    if (!staysInside(base, resource)) {
      throw new TypeError('A resource of an organization is a path under that organization');
    }
    const linked = anySignal([options.signal, closing.signal]);
    try {
      const result = await call(`${base}${resource}`, { ...options, signal: linked.signal });
      closing.signal.throwIfAborted();
      return result;
    } finally {
      linked.release();
    }
  }

  return {
    tenantId,
    signal: closing.signal,
    request: (resource, options) => within(request, resource, options),
    requestVersioned: (resource, options) => within(requestVersioned, resource, options),
    close() {
      closing.abort(cancellation('The organization of this request is no longer on screen'));
    },
  };
}
