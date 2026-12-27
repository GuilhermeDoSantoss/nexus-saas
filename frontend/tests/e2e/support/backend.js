/**
 * Simulated backend answers for the page tests.
 *
 * The answers are fulfilled inside the browser, so no request leaves it and the tests need no
 * infrastructure. Every answer has the shape the real contract defines (openapi/nexus-api.yaml):
 * a test that passes against a shape the backend never sends proves nothing.
 */
import { BUILT_PAGES_URL } from './servers.js';

export const SESSION = {
  identityId: '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a',
  displayName: 'Bruno Lima',
  firstAccess: false,
  // Same origin as the pages under test, so the navigation after sign-out can be observed.
  identityProviderLogoutUrl: `${BUILT_PAGES_URL}/?left=provider`,
};

export const CSRF_TOKEN = 'e2e-csrf-token';

/** A Problem Details answer as the backend writes it. */
export function problem(status, code, correlationId = '0f8fad5b-d9cb-469f-a165-70867728950e') {
  return {
    status,
    contentType: 'application/problem+json',
    headers: { 'X-Correlation-Id': correlationId },
    body: JSON.stringify({
      type: `/problems/${code}`,
      title: 'Problem',
      status,
      code,
      correlationId,
    }),
  };
}

/**
 * Gives the browser the CSRF cookie the backend issues on the first answer of the browser API.
 *
 * @param {import('@playwright/test').BrowserContext} context
 * @param {string} baseURL
 */
export async function withCsrfCookie(context, baseURL) {
  await context.addCookies([{ name: 'XSRF-TOKEN', value: CSRF_TOKEN, url: baseURL }]);
}

/**
 * Answers the session request.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} answer what `route.fulfill` receives
 * @returns {Promise<{ count: () => number }>} how many times the session was asked for
 */
export async function answerSession(page, answer) {
  let requests = 0;
  await page.route('**/app/api/v1/session', (route) => {
    requests += 1;
    return route.fulfill(answer);
  });
  return { count: () => requests };
}

/**
 * A token of the form an invitation link carries (43 URL-safe characters), built so that no
 * literal in the tests looks like a secret to a scanner. It names no invitation anywhere.
 */
export const INVITATION_TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

export const signedIn = (session = SESSION) => ({ json: session });
export const signedOut = () => problem(401, 'auth.authentication_required');
export const sessionExpired = () => problem(401, 'auth.session_expired');

/**
 * Organizations of the signed-in person, as `GET /app/api/v1/organizations` lists them: one the
 * person owns, one where the person manages projects, and one that is suspended.
 */
export const AURORA = {
  id: '7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};
export const LUME = {
  id: '1f6b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d',
  name: 'Agência Lume Digital',
  slug: 'agencia-lume-digital',
  status: 'ACTIVE',
  role: 'MANAGER',
};
export const VERTICE = {
  id: '9a8b7c6d-5e4f-4d3c-9b2a-1f0e9d8c7b6a',
  name: 'Vértice Serviços Empresariais',
  slug: 'vertice-servicos',
  status: 'SUSPENDED',
  role: 'VIEWER',
};

/**
 * Answers the list of the person's organizations.
 *
 * Only the read is answered: a `POST` to the same path is the creation of an organization, which
 * each test answers for itself, and one that reaches this handler fails the test loudly instead of
 * being answered with a list.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object[] | object} answer the organizations to list, or what `route.fulfill` receives
 *   for a refusal
 * @returns {Promise<{ count: () => number }>} how many times the list was asked for
 */
export async function answerOrganizations(page, answer) {
  let requests = 0;
  await page.route('**/app/api/v1/organizations', (route) => {
    if (route.request().method() !== 'GET') {
      return route.fallback();
    }
    requests += 1;
    return route.fulfill(Array.isArray(answer) ? { json: { items: answer } } : answer);
  });
  return { count: () => requests };
}

/**
 * Answers the read of one organization, as `GET /app/api/v1/organizations/{tenantId}` does.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId the organization of the route
 * @param {object} answer the organization, or what `route.fulfill` receives for a refusal
 * @returns {Promise<{ count: () => number }>} how many times it was read
 */
export async function answerOrganization(page, tenantId, answer) {
  let requests = 0;
  await page.route(`**/app/api/v1/organizations/${tenantId}`, (route) => {
    requests += 1;
    return route.fulfill(
      'status' in answer && typeof answer.status === 'number'
        ? answer
        : { json: answer, headers: { ETag: '"1.e2e"' } },
    );
  });
  return { count: () => requests };
}

/**
 * A signed-in person with the given organizations: the two answers every internal page starts
 * from.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {object} [options.session] the session answer; defaults to {@link SESSION}
 * @param {object[]} [options.organizations] the organizations listed; defaults to the three above
 * @returns {Promise<void>}
 */
export async function signedInWith(
  page,
  { session = SESSION, organizations = [AURORA, LUME, VERTICE] } = {},
) {
  await answerSession(page, signedIn(session));
  await answerOrganizations(page, organizations);
}

/**
 * Answers the sign-out and records each request that reached it.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} answer what `route.fulfill` receives
 * @returns {Promise<import('@playwright/test').Request[]>} the requests, as they arrive
 */
export async function answerSignOut(page, answer) {
  const requests = [];
  await page.route('**/app/logout', (route) => {
    requests.push(route.request());
    return route.fulfill(answer);
  });
  return requests;
}
