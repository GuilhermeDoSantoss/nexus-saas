/**
 * Sign-in of the synthetic people of the local realm, for the tests that run against the real
 * application and the real identity provider (the `runtime` project).
 *
 * The people are the ones the local realm declares (infra/keycloak/realm/nexus-realm.json); they
 * exist nowhere else. Their password comes from NEXUS_SYNTHETIC_USER_PASSWORD (it is in `.env`).
 * It is typed into the provider's own form, on the provider's origin, and is never printed, logged
 * or attached to a report.
 */
import { expect } from '@playwright/test';

/**
 * @typedef {object} SyntheticPerson
 * @property {string} username the name typed at the provider
 * @property {string} name the display name the provider sends, as the interface shows it
 * @property {string} email the address of the account, the one an invitation has to be sent to
 */

/** @type {SyntheticPerson} */
export const ANA = {
  username: 'ana.synthetic',
  name: 'Ana Synthetic',
  email: 'ana.synthetic@example.test',
};

/** @type {SyntheticPerson} */
export const BRUNO = {
  username: 'bruno.synthetic',
  name: 'Bruno Synthetic',
  email: 'bruno.synthetic@example.test',
};

/** @type {SyntheticPerson} */
export const CARLA = {
  username: 'carla.synthetic',
  name: 'Carla Synthetic',
  email: 'carla.synthetic@example.test',
};

const PASSWORD = process.env.NEXUS_SYNTHETIC_USER_PASSWORD ?? '';

/**
 * Where the start page sends a signed-in person, by how many organizations they have (see
 * src/features/home/start-destination.js). A sign-in is over when the browser is on one of them:
 * the start page itself (`/home`) shows nothing and is left at once.
 */
const DESTINATIONS = ['/overview', '/organizations', '/new-organization'];

/**
 * Waits until the page is on the application page the sign-in leads to.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
export function arrival(page) {
  return page.waitForURL((url) => DESTINATIONS.includes(url.pathname));
}

/**
 * Fills the provider's sign-in form on the page that is showing it.
 *
 * @param {import('@playwright/test').Page} page a page on the provider's sign-in form
 * @param {SyntheticPerson} person who signs in
 * @returns {Promise<void>} resolves once the form was submitted
 */
async function submitProviderForm(page, person) {
  expect(PASSWORD, 'NEXUS_SYNTHETIC_USER_PASSWORD must be set (it is in .env)').not.toBe('');
  await page.locator('#username').fill(person.username);
  await page.locator('#password').fill(PASSWORD);
  await page.locator('#kc-login').click();
}

/**
 * Signs in at the identity provider's form, starting from the entry page.
 *
 * @param {import('@playwright/test').Page} page a page of a browser that has no session
 * @param {SyntheticPerson} [person] who signs in; Ana when omitted
 * @returns {Promise<void>} resolves once the browser is back on the application, on the page the
 *   start page chose for this person
 */
export async function signIn(page, person = ANA) {
  await page.goto('/');
  await page.getByRole('link', { name: 'Entrar' }).first().click();
  // The provider's own page, on its own origin: the application never sees the password.
  await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/auth/);
  await submitProviderForm(page, person);
  await arrival(page);
}

/**
 * Follows a sign-in that was already started on a page (a tab opened by a "sign in in a new tab"
 * link) until the application page it leads to.
 *
 * The provider keeps its own session, so it normally sends the browser straight back without
 * asking anything; when that session is gone too, or never existed in this browser, it shows the
 * form, which is then filled.
 *
 * @param {import('@playwright/test').Page} page a page that was sent to the sign-in route
 * @param {SyntheticPerson} [person] who signs in when the provider asks; Ana when omitted
 * @returns {Promise<void>} resolves once the page is on the application
 */
export async function finishSignIn(page, person = ANA) {
  const form = page.locator('#kc-login');
  await Promise.race([arrival(page), form.waitFor()]);
  if (await form.isVisible()) {
    await submitProviderForm(page, person);
    await arrival(page);
  }
}
