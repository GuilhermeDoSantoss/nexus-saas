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

export const signedIn = (session = SESSION) => ({ json: session });
export const signedOut = () => problem(401, 'auth.authentication_required');
export const sessionExpired = () => problem(401, 'auth.session_expired');
