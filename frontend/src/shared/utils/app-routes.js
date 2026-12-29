/**
 * Addresses of the internal pages, and the organization an address names.
 *
 * The interface is a set of real documents (ADR-010), so "which organization is on screen" cannot
 * live in a variable that survives navigation, and must not live in web storage: storage is shared
 * by every tab of the browser, and a person working on two organizations in two tabs would have
 * each tab overwrite the other. The organization is therefore part of the address of the page,
 * `?organization=<id>`. Each tab carries its own, a reload keeps it, a link can be shared, and
 * nothing one tab does can change what another is looking at.
 *
 * The address is input like any other. It is read here, checked for form and then handed to
 * `createOrganizationScope`, which builds request paths from it; the backend decides whether the
 * signed-in person may see that organization, on every request.
 *
 * The addresses below are the ones the backend serves (the StaticPage catalog). The entry page and
 * the page a sign-in lands on are in session-api.js, next to the navigation that starts a sign-in.
 */
import { isOrganizationId, isResourceId } from './identifiers.js';

/** The organizations of the signed-in person: where one is chosen. */
export const ORGANIZATIONS_PATH = '/organizations';

/** Form that creates an organization. */
export const NEW_ORGANIZATION_PATH = '/new-organization';

/** One organization; which one is named by {@link ORGANIZATION_PARAMETER}. */
export const OVERVIEW_PATH = '/overview';

/** The projects of one organization, named by {@link ORGANIZATION_PARAMETER}. */
export const PROJECTS_PATH = '/projects';

/** One project; which one is named by {@link PROJECT_PARAMETER}, next to its organization. */
export const PROJECT_PATH = '/project';

/** Members and invitations of one organization, named by {@link ORGANIZATION_PARAMETER}. */
export const MEMBERS_PATH = '/members';

/** The plan in force of one organization and its usage, named by {@link ORGANIZATION_PARAMETER}. */
export const PLAN_PATH = '/plan';

/** The audit trail of one organization, named by {@link ORGANIZATION_PARAMETER}. */
export const AUDIT_PATH = '/audit';

/** The data of one organization and what changes them, named by {@link ORGANIZATION_PARAMETER}. */
export const SETTINGS_PATH = '/settings';

/** Acceptance of an invitation; the token travels in the fragment (invitation-token.js). */
export const INVITATION_PATH = '/invitation';

/** Query parameter that names the organization of a page. */
export const ORGANIZATION_PARAMETER = 'organization';

/** Query parameter that names the project of a page, inside its organization. */
export const PROJECT_PARAMETER = 'project';

/**
 * Mark that asks a page to start by offering its creation: a new project on the projects page, an
 * invitation on the members page. A shortcut on another page carries it.
 *
 * Anybody can type it into an address or send it in a link, so all it does is open a dialog the
 * person could have opened with a button; nothing is created until they fill it in and confirm.
 */
export const NEW_MARK = 'new';

/**
 * The address of one of the pages of an organization.
 *
 * Built with `URLSearchParams`, never by concatenation, and only from a well-formed identifier:
 * the value comes from a response of the API and ends up in an `href`.
 *
 * @param {string} path one of the page paths above
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {Record<string, string>} [extra] other parameters of the address
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
function organizationPageAddress(path, tenantId, extra = {}) {
  if (!isOrganizationId(tenantId)) {
    throw new TypeError('The address of an organization needs the identifier the backend listed');
  }
  const query = new URLSearchParams({ [ORGANIZATION_PARAMETER]: tenantId, ...extra });
  return `${path}?${query}`;
}

/**
 * The address of the page of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {Record<string, string>} [extra] other parameters of the address, for instance the mark
 *   that tells the page it was reached right after a creation
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function overviewAddress(tenantId, extra = {}) {
  return organizationPageAddress(OVERVIEW_PATH, tenantId, extra);
}

/**
 * The address of the members and invitations of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {Record<string, string>} [extra] other parameters of the address, for instance
 *   {@link NEW_MARK}
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function membersAddress(tenantId, extra = {}) {
  return organizationPageAddress(MEMBERS_PATH, tenantId, extra);
}

/**
 * The address of the projects of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {Record<string, string>} [extra] other parameters of the address, for instance
 *   {@link NEW_MARK}
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function projectsAddress(tenantId, extra = {}) {
  return organizationPageAddress(PROJECTS_PATH, tenantId, extra);
}

/**
 * The address of the plan of an organization and its usage.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function planAddress(tenantId) {
  return organizationPageAddress(PLAN_PATH, tenantId);
}

/**
 * The address of the audit trail of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {Record<string, string>} [extra] the filters the page opens with (audit-filters.js)
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function auditAddress(tenantId, extra = {}) {
  return organizationPageAddress(AUDIT_PATH, tenantId, extra);
}

/**
 * The address of the settings of an organization.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when `tenantId` is not a canonical version 4 UUID
 */
export function settingsAddress(tenantId) {
  return organizationPageAddress(SETTINGS_PATH, tenantId);
}

/**
 * The address of the page of one project.
 *
 * @param {string} tenantId identifier of the organization, as the backend listed it
 * @param {string} projectId identifier of the project, as the API answered it
 * @returns {string} a same-origin path with its query string
 * @throws {TypeError} when either identifier does not have the form of one
 */
export function projectAddress(tenantId, projectId) {
  if (!isResourceId(projectId)) {
    throw new TypeError('The address of a project needs the identifier the API answered');
  }
  return organizationPageAddress(PROJECT_PATH, tenantId, { [PROJECT_PARAMETER]: projectId });
}

/**
 * Reads a mark another page left in the address and takes it out, so that what it asks for happens
 * once: a reload, the back button and a copied address do not repeat it.
 *
 * @param {string} mark the name of the parameter; it counts only with the value `1`
 * @returns {boolean} whether the address carried the mark
 */
export function takeAddressMark(mark) {
  const address = new URL(window.location.href);
  if (address.searchParams.get(mark) !== '1') {
    return false;
  }
  address.searchParams.delete(mark);
  window.history.replaceState(null, '', `${address.pathname}${address.search}${address.hash}`);
  return true;
}

/**
 * The project the current address names.
 *
 * Read like the organization: a missing parameter, a repeated one and a value that is not an
 * identifier are all "no project", and nothing of a malformed value becomes part of a request.
 *
 * @param {string} [search] the query string of the address; defaults to the current one
 * @returns {string | null} the identifier in lower case, or null when the address names none
 */
export function projectInAddress(search = window.location.search) {
  const values = new URLSearchParams(search).getAll(PROJECT_PARAMETER);
  if (values.length !== 1 || !isResourceId(values[0])) {
    return null;
  }
  return values[0].toLowerCase();
}

/**
 * The organization the current address names.
 *
 * A missing parameter, a repeated one and a value that is not an identifier are all "no
 * organization": the page then shows that it found none, exactly as it does for an identifier the
 * backend refuses. Nothing of a malformed value is ever used to build a request.
 *
 * @param {string} [search] the query string of the address; defaults to the current one
 * @returns {string | null} the identifier in lower case, or null when the address names none
 */
export function organizationInAddress(search = window.location.search) {
  const values = new URLSearchParams(search).getAll(ORGANIZATION_PARAMETER);
  if (values.length !== 1 || !isOrganizationId(values[0])) {
    return null;
  }
  return values[0].toLowerCase();
}
