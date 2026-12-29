/**
 * The built interface served by the real application, with the real identity provider (the Compose
 * environment). Nothing is simulated here: these scenarios prove the delivery that the other
 * projects cannot, namely that the packaged pages load under the content security policy the
 * application sends, and that sign-in, the session and sign-out work end to end in a browser.
 *
 * Preconditions: the environment is up (`docker compose up --detach --build --wait`) and the
 * password of the synthetic person of the local realm is in NEXUS_SYNTHETIC_USER_PASSWORD (it is
 * in `.env`; see ../support/sign-in.js).
 *
 * The scenarios share one account at the identity provider, so the project runs them one at a time
 * (see playwright.config.js) and each one starts from a browser without cookies.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { ANA, signIn } from '../support/sign-in.js';

/** The pages behind the sign-in, by the address the application serves each one at. */
const INTERNAL_PAGES = [
  '/home',
  '/organizations',
  '/new-organization',
  '/overview?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/projects?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/project?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&project=d1000000-0000-4000-8000-000000000001',
  '/members?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/plan?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/audit?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/settings?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
];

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
    // The image carries the whole landing page, not an older build of the entry page: the five
    // sections and the closing call, each under its own heading.
    await expect(page.getByRole('heading', { level: 2 })).toHaveCount(6);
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

  for (const path of INTERNAL_PAGES) {
    test(`a visitor without a session who opens ${path.split('?')[0]} is sent to the entry page`, async ({
      page,
    }) => {
      const answer = await page.goto(path);

      // The page is a static file, delivered to anybody under the policy; what it shows depends
      // on the session, and the API is what refuses a visitor.
      expect(answer?.status()).toBe(200);
      expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
      await expect(page).toHaveURL(/\/$/);
      await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
      // Not announced as an expired session: this visitor never had one.
      await expect(page.getByText('Sua sessão terminou')).toHaveCount(0);
    });
  }

  test('an address outside the page catalog is denied, whatever the build contains', async ({
    request,
  }) => {
    for (const path of [
      '/index.html',
      '/home.html',
      '/organizations.html',
      '/new-organization.html',
      '/overview.html',
      '/projects.html',
      '/project.html',
      '/members.html',
      '/plan.html',
      '/audit.html',
      '/settings.html',
      '/invitation.html',
      '/styleguide',
      '/styleguide.html',
    ]) {
      const response = await request.get(path, { maxRedirects: 0 });
      expect(response.status(), path).toBeGreaterThanOrEqual(400);
      expect(await response.text(), path).not.toContain('<!doctype html>');
    }
  });
});

test.describe('sign-in, session and sign-out with the identity provider', () => {
  test('a person signs in, is recognized by name, and signing out ends both sessions', async ({
    page,
    baseURL,
  }) => {
    // The sign-in ends on the page the start page chose for this person, whichever it is.
    await signIn(page);

    // The list of organizations, loaded under observation: the sign-in itself went through the
    // provider's pages, whose console is not ours to assert on.
    const console = watchConsole(page);
    const answer = await page.goto('/organizations');
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
    // The name the provider sent, shown by the header: the session contract carries it.
    const accountMenu = page.getByRole('button', { name: `Menu da conta de ${ANA.name}` });
    await expect(accountMenu).toBeVisible();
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
    await page.goto('/organizations');
    await page.getByRole('button', { name: `Menu da conta de ${ANA.name}` }).click();
    await page.locator('.nx-account-menu').getByRole('button', { name: 'Sair' }).click();
    await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/logout/);
    await page.locator('#kc-logout').click();
    await page.waitForURL(`${baseURL}/`);
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();

    // Both sessions are over: an internal page no longer opens, and the next sign-in asks for
    // the password again instead of passing straight through the provider.
    await page.goto('/organizations');
    await expect(page).toHaveURL(/\/$/);
    await page.getByRole('link', { name: 'Entrar' }).first().click();
    await expect(page.locator('#kc-login')).toBeVisible();
  });
});
