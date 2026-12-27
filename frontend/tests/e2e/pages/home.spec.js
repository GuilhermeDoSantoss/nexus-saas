/**
 * Start of a signed-in person (`/home`): the page shows nothing of its own and sends the browser
 * to the page that fits the organizations the person has. The backend answers are simulated
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  LUME,
  SESSION,
  VERTICE,
  answerOrganizations,
  answerSession,
  answerSignOut,
  problem,
  sessionExpired,
  signedIn,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';

test.describe('start page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('sends a person without organizations to create the first one', async ({ page }) => {
    const console = watchConsole(page);
    await signedInWith(page, { organizations: [] });

    await page.goto('/home');

    await expect(page).toHaveURL('/new-organization');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Crie sua organização');
    console.expectClean();
  });

  test('sends a person with one active organization straight to it', async ({ page }) => {
    await signedInWith(page, { organizations: [AURORA] });
    await page.route(`**/app/api/v1/organizations/${AURORA.id}`, (route) =>
      route.fulfill({ json: AURORA }),
    );

    await page.goto('/home');

    await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
  });

  test('shows the list when the only organization is suspended', async ({ page }) => {
    await signedInWith(page, { organizations: [VERTICE] });

    await page.goto('/home');

    await expect(page).toHaveURL('/organizations');
    await expect(page.getByRole('list', { name: 'Suas organizações' })).toContainText('Suspensa');
  });

  test('asks a person with several organizations to choose', async ({ page }) => {
    await signedInWith(page, { organizations: [AURORA, LUME] });

    await page.goto('/home');

    await expect(page).toHaveURL('/organizations');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
  });

  test('leaves no entry in the history: "back" does not return to the start page', async ({
    page,
  }) => {
    // A navigation that a script starts before the document finished loading replaces the entry
    // of the history whatever call starts it (HTML, "Location-object navigate"), so answers that
    // arrive early would hide a page that left with `location.assign`. The organizations are
    // answered only after the load event, which is when `page.goto` returns: from then on only
    // `location.replace` keeps the start page out of the history. That is the case of a person
    // on a slow connection, and the one this test is about.
    let release;
    const loaded = new Promise((resolve) => {
      release = resolve;
    });
    await answerSession(page, signedIn());
    await page.route('**/app/api/v1/organizations', async (route) => {
      await loaded;
      await route.fulfill({ json: { items: [AURORA, LUME] } });
    });
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();

    await page.goto('/home');
    release();
    await expect(page).toHaveURL('/organizations');
    await page.goBack();

    await expect(page).toHaveURL('/');
  });

  test('shows a skeleton until the answers arrive', async ({ page }) => {
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    await page.route('**/app/api/v1/session', async (route) => {
      await held;
      await route.fulfill(signedIn());
    });
    await answerOrganizations(page, [AURORA, LUME]);

    await page.goto('/home');

    await expect(page.getByRole('status')).toHaveText('Carregando suas organizações');
    await expect(page.locator('#home-content')).toHaveAttribute('aria-busy', 'true');
    release();
    await expect(page).toHaveURL('/organizations');
  });

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());
    const organizations = await answerOrganizations(page, [AURORA]);

    await page.goto('/home');

    await expect(page).toHaveURL('/');
    await expect(page.getByRole('status')).toHaveCount(0);
    // Nothing of an organization is asked for on behalf of a visitor.
    expect(organizations.count()).toBe(0);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto('/home');

    await expect(page).toHaveURL('/?session=expired');
    await expect(page.getByRole('status')).toContainText('Sua sessão terminou.');
  });

  test('explains a failure of the session, offers a retry and shows the correlation id', async ({
    page,
  }) => {
    let answer = problem(
      503,
      'platform.dependency_unavailable',
      'c0ffee00-0000-4000-8000-000000000001',
    );
    await page.route('**/app/api/v1/session', (route) => route.fulfill(answer));
    await answerOrganizations(page, [AURORA, LUME]);

    await page.goto('/home');

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      'Serviço temporariamente indisponível',
    );
    await expect(alert).toContainText('c0ffee00-0000-4000-8000-000000000001');
    await expect(alert).not.toContainText('platform.dependency_unavailable');
    await expect(page).toHaveURL('/home');

    answer = signedIn();
    await page.getByRole('button', { name: 'Tentar novamente' }).click();

    await expect(page).toHaveURL('/organizations');
  });

  test('goes nowhere when the organizations cannot be listed, and still offers the way out', async ({
    page,
  }) => {
    await answerSession(page, signedIn());
    await answerOrganizations(page, problem(503, 'platform.dependency_unavailable'));
    const signOuts = await answerSignOut(page, { status: 204 });

    await page.goto('/home');

    await expect(page.getByRole('alert')).toContainText('Serviço temporariamente indisponível');
    await expect(page.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
    await expect(page).toHaveURL('/home');
    // Without the list, the switcher is a link to the page that lists them.
    await expect(
      page.getByRole('banner').getByRole('link', { name: 'Organizações' }),
    ).toHaveAttribute('href', '/organizations');

    await page.getByRole('button', { name: `Menu da conta de ${SESSION.displayName}` }).click();
    await page.getByRole('button', { name: 'Sair' }).click();
    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('goes nowhere on a list that is not what the contract defines', async ({ page }) => {
    await answerSession(page, signedIn());
    await answerOrganizations(page, { json: { items: [{ ...AURORA, id: '../../app/logout' }] } });

    await page.goto('/home');

    await expect(page.getByRole('alert')).toBeVisible();
    await expect(page).toHaveURL('/home');
  });

  test('explains a failure when the backend cannot be reached', async ({ page }) => {
    await page.route('**/app/api/v1/session', (route) => route.abort('connectionrefused'));

    await page.goto('/home');

    await expect(page.getByRole('alert')).toContainText('Sem conexão com o servidor');
    await expect(page.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
  });

  test('has no accessibility problem in the error state', async ({ page }) => {
    await answerSession(page, problem(503, 'platform.dependency_unavailable'));
    await page.goto('/home');
    await expect(page.getByRole('alert')).toBeVisible();

    await expectAccessible(page);
  });
});

test.describe('start page without JavaScript', () => {
  test.use({ javaScriptEnabled: false });

  test('says that JavaScript is needed instead of staying blank', async ({ page }) => {
    await page.goto('/home');

    await expect(page.getByRole('alert')).toContainText('O Nexus precisa de JavaScript');
  });
});
