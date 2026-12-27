/**
 * Sign-in of the synthetic person of the local realm, for the tests that run against the real
 * application and the real identity provider (the `runtime` project).
 *
 * The password comes from NEXUS_SYNTHETIC_USER_PASSWORD (it is in `.env`). It is typed into the
 * provider's own form, on the provider's origin, and is never printed, logged or attached to a
 * report.
 */
import { expect } from '@playwright/test';

const SYNTHETIC_PERSON = 'ana.synthetic';
const PASSWORD = process.env.NEXUS_SYNTHETIC_USER_PASSWORD ?? '';

/**
 * Fills the provider's sign-in form on the page that is showing it.
 *
 * @param {import('@playwright/test').Page} page a page on the provider's sign-in form
 * @returns {Promise<void>} resolves once the form was submitted
 */
async function submitProviderForm(page) {
  expect(PASSWORD, 'NEXUS_SYNTHETIC_USER_PASSWORD must be set (it is in .env)').not.toBe('');
  await page.locator('#username').fill(SYNTHETIC_PERSON);
  await page.locator('#password').fill(PASSWORD);
  await page.locator('#kc-login').click();
}

/**
 * Signs in at the identity provider's form, starting from the entry page.
 *
 * @param {import('@playwright/test').Page} page a page of a browser that has no session
 * @returns {Promise<void>} resolves once the browser is back on the application's start page
 */
export async function signIn(page) {
  await page.goto('/');
  await page.getByRole('link', { name: 'Entrar' }).first().click();
  // The provider's own page, on its own origin: the application never sees the password.
  await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/auth/);
  await submitProviderForm(page);
  await page.waitForURL('**/home');
}

/**
 * Follows a sign-in that was already started on a page (a tab opened by the "sign in again" link)
 * until the application's start page.
 *
 * The provider keeps its own session, so it normally sends the browser straight back without
 * asking anything; when that session is gone too, it shows the form, which is then filled.
 *
 * @param {import('@playwright/test').Page} page a page that was sent to the sign-in route
 * @returns {Promise<void>} resolves once the page is on the application's start page
 */
export async function finishSignIn(page) {
  const form = page.locator('#kc-login');
  await Promise.race([page.waitForURL('**/home'), form.waitFor()]);
  if (await form.isVisible()) {
    await submitProviderForm(page);
    await page.waitForURL('**/home');
  }
}
