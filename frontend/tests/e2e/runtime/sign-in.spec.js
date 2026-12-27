/**
 * The built interface served by the real application, with the real identity provider (the Compose
 * environment). Nothing is simulated here: these scenarios prove the delivery that the other
 * projects cannot, namely that the packaged pages load under the content security policy the
 * application sends, and that sign-in, the session and sign-out work end to end in a browser.
 *
 * Preconditions: the environment is up (`docker compose up --detach --build --wait`) and the
 * password of the synthetic person of the local realm is in NEXUS_SYNTHETIC_USER_PASSWORD (it is
 * in `.env`). The password is typed into the provider's own form and never printed.
 *
 * The scenarios share one account at the identity provider, so the project runs them one at a time
 * (see playwright.config.js) and each one starts from a browser without cookies.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';

const SYNTHETIC_PERSON = 'ana.synthetic';
const PASSWORD = process.env.NEXUS_SYNTHETIC_USER_PASSWORD ?? '';

/**
 * Signs in at the identity provider's form, starting from the entry page.
 *
 * @param {import('@playwright/test').Page} page a page of a browser that has no session
 * @returns {Promise<void>} resolves once the browser is back on the application's start page
 */
async function signIn(page) {
  expect(PASSWORD, 'NEXUS_SYNTHETIC_USER_PASSWORD must be set (it is in .env)').not.toBe('');
  await page.goto('/');
  await page.getByRole('link', { name: 'Entrar' }).first().click();
  // The provider's own page, on its own origin: the application never sees the password.
  await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/auth/);
  await page.locator('#username').fill(SYNTHETIC_PERSON);
  await page.locator('#password').fill(PASSWORD);
  await page.locator('#kc-login').click();
  await page.waitForURL('**/home');
}

test.describe('interface served by the application', () => {
  test('the entry page loads every file under the policy the application sends', async ({
    page,
  }) => {
    const console = watchConsole(page);
    /** @type {import('@playwright/test').Response[]} */
    const files = [];
    page.on('response', (response) => {
      if (new URL(response.url()).pathname.startsWith('/assets/')) {
        files.push(response);
      }
    });

    const answer = await page.goto('/');

    expect(answer?.status()).toBe(200);
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    expect(answer?.headers()['cache-control']).toBe('no-cache');
    expect(answer?.headers()['x-content-type-options']).toBe('nosniff');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Projetos e tarefas da sua empresa em um só lugar',
    );
    // The typeface is the last file to arrive; once it is in use, every file has been requested.
    await page.evaluate(() => document.fonts.ready);
    expect(files.length).toBeGreaterThan(0);
    for (const file of files) {
      expect(file.status(), file.url()).toBe(200);
      expect(file.headers()['cache-control'], file.url()).toContain('immutable');
    }
    expect(await page.evaluate(() => document.fonts.check('16px "Inter Variable"'))).toBe(true);
    await expectAccessible(page);
    // No blocked resource, no policy violation, no failed request and no uncaught error.
    console.expectClean();
  });

  test('a visitor without a session who opens the start page is sent to the entry page', async ({
    page,
  }) => {
    await page.goto('/home');

    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
    // Not announced as an expired session: this visitor never had one.
    await expect(page.getByText('Sua sessão terminou')).toHaveCount(0);
  });

  test('an address outside the page catalog is denied, whatever the build contains', async ({
    request,
  }) => {
    for (const path of ['/index.html', '/home.html', '/styleguide', '/styleguide.html']) {
      const response = await request.get(path, { maxRedirects: 0 });
      expect(response.status(), path).toBeGreaterThanOrEqual(400);
      expect(await response.text(), path).not.toContain('<!doctype html>');
    }
  });
});

test.describe('sign-in, session and sign-out with the identity provider', () => {
  test('a person signs in, sees the start page, and signing out ends both sessions', async ({
    page,
    baseURL,
  }) => {
    await signIn(page);

    // The start page, loaded again under observation: the sign-in itself went through the
    // provider's pages, whose console is not ours to assert on.
    const console = watchConsole(page);
    const answer = await page.reload();
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Início');
    const sessionCard = page.getByRole('region', { name: 'Sua sessão' });
    await expect(sessionCard).toContainText('Ativa');
    await expect(sessionCard.locator('.nx-code')).toHaveText(
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
    );
    await expectAccessible(page);
    console.expectClean();

    // Tokens stay on the server: the page holds nothing in web storage, and the session cookie
    // cannot be read by script.
    const exposure = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
      cookies: document.cookie,
    }));
    expect(exposure.local).toBe(0);
    expect(exposure.session).toBe(0);
    expect(exposure.cookies).not.toContain('NEXUS_SESSION');
    const sessionCookie = (await page.context().cookies()).find(
      (cookie) => cookie.name === 'NEXUS_SESSION',
    );
    expect(sessionCookie?.httpOnly).toBe(true);
    expect(sessionCookie?.sameSite).toBe('Lax');

    // The entry page recognizes the session and offers the way back instead of a second sign-in.
    await page.goto('/');
    await expect(page.getByRole('link', { name: 'Ir para o início' }).first()).toHaveAttribute(
      'href',
      '/home',
    );

    // Sign-out: the local session ends through the API, then the browser goes to the provider,
    // which asks for confirmation because the application sends no token along.
    await page.goto('/home');
    await page.getByRole('main').getByRole('button', { name: 'Sair' }).click();
    await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/logout/);
    await page.locator('#kc-logout').click();
    await page.waitForURL(`${baseURL}/`);
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();

    // Both sessions are over: the start page no longer opens, and the next sign-in asks for the
    // password again instead of passing straight through the provider.
    await page.goto('/home');
    await expect(page).toHaveURL(/\/$/);
    await page.getByRole('link', { name: 'Entrar' }).first().click();
    await expect(page.locator('#kc-login')).toBeVisible();
  });
});
