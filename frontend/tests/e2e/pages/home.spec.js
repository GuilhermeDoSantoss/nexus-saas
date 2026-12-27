/**
 * Start page (`/home`): the states of the screen and the sign-out, for each backend answer. The
 * backend answers are simulated (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  CSRF_TOKEN,
  SESSION,
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';

/** Answers the sign-out and records each request that reached it. */
async function answerSignOut(page, answer) {
  const requests = [];
  await page.route('**/app/logout', (route) => {
    requests.push(route.request());
    return route.fulfill(answer);
  });
  return requests;
}

test.describe('start page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('shows the session of a signed-in person', async ({ page }) => {
    const console = watchConsole(page);
    await answerSession(page, signedIn());

    await page.goto('/home');

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Início');
    await expect(page.getByText('Você está conectado ao Nexus.')).toBeVisible();
    const card = page.getByRole('region', { name: 'Sua sessão' });
    await expect(card.getByText('Ativa')).toBeVisible();
    await expect(card.getByText(SESSION.identityId)).toBeVisible();
    await expect(card.getByRole('button', { name: 'Sair' })).toBeEnabled();
    await expect(page.locator('#home-content')).not.toHaveAttribute('aria-busy');
    console.expectClean();
  });

  test('welcomes a first access', async ({ page }) => {
    await answerSession(page, signedIn({ ...SESSION, firstAccess: true }));

    await page.goto('/home');

    await expect(page.getByText('Seu acesso foi criado. Boas-vindas ao Nexus.')).toBeVisible();
  });

  test('shows a skeleton until the session answers', async ({ page }) => {
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    await page.route('**/app/api/v1/session', async (route) => {
      await held;
      await route.fulfill(signedIn());
    });

    await page.goto('/home');

    await expect(page.getByRole('status')).toHaveText('Carregando sua sessão');
    await expect(page.locator('#home-content')).toHaveAttribute('aria-busy', 'true');
    release();
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Início');
    await expect(page.getByRole('status')).toHaveCount(0);
  });

  test('writes an identifier with markup as text', async ({ page }) => {
    const console = watchConsole(page);
    const hostile = '<img src=x onerror="document.title=\'pwned\'">';
    await answerSession(page, signedIn({ ...SESSION, identityId: hostile }));

    await page.goto('/home');

    await expect(page.getByRole('region', { name: 'Sua sessão' }).getByText(hostile)).toBeVisible();
    await expect(page.locator('main img')).toHaveCount(0);
    await expect(page).toHaveTitle('Início · Nexus');
    console.expectClean();
  });

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/home');

    await expect(page).toHaveURL('/');
    await expect(page.getByRole('status')).toHaveCount(0);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto('/home');

    await expect(page).toHaveURL('/?session=expired');
    await expect(page.getByRole('status')).toContainText('Sua sessão terminou.');
  });

  test('explains a failure, offers a retry and shows the correlation id', async ({ page }) => {
    let answer = problem(
      503,
      'platform.dependency_unavailable',
      'c0ffee00-0000-4000-8000-000000000001',
    );
    await page.route('**/app/api/v1/session', (route) => route.fulfill(answer));

    await page.goto('/home');

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      'Serviço temporariamente indisponível',
    );
    await expect(alert).toContainText('c0ffee00-0000-4000-8000-000000000001');
    await expect(alert).not.toContainText('platform.dependency_unavailable');

    answer = signedIn();
    await page.getByRole('button', { name: 'Tentar novamente' }).click();

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Início');
  });

  test('explains a failure when the backend cannot be reached', async ({ page }) => {
    await page.route('**/app/api/v1/session', (route) => route.abort('connectionrefused'));

    await page.goto('/home');

    await expect(page.getByRole('alert')).toContainText('Sem conexão com o servidor');
    await expect(page.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
  });

  test('signs out with the CSRF token and then leaves through the identity provider', async ({
    page,
  }) => {
    await answerSession(page, signedIn());
    const signOuts = await answerSignOut(page, { status: 204 });
    await page.goto('/home');

    await page
      .getByRole('region', { name: 'Sua sessão' })
      .getByRole('button', { name: 'Sair' })
      .click();

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
    expect(signOuts[0].method()).toBe('POST');
    expect(signOuts[0].headers()['x-xsrf-token']).toBe(CSRF_TOKEN);
  });

  test('sends one sign-out for repeated activations', async ({ page }) => {
    await answerSession(page, signedIn());
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    const signOuts = [];
    await page.route('**/app/logout', async (route) => {
      signOuts.push(route.request());
      await held;
      await route.fulfill({ status: 204 });
    });
    await page.goto('/home');
    const button = page
      .getByRole('region', { name: 'Sua sessão' })
      .getByRole('button', { name: 'Sair' });

    await button.click();
    await expect(button).toBeDisabled();
    await expect(button).toHaveAttribute('aria-busy', 'true');
    await button.click({ force: true });
    release();

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('says so when the sign-out fails, and keeps the person on the page', async ({ page }) => {
    await answerSession(page, signedIn());
    await answerSignOut(page, problem(503, 'platform.dependency_unavailable'));
    await page.goto('/home');
    const button = page
      .getByRole('region', { name: 'Sua sessão' })
      .getByRole('button', { name: 'Sair' });

    await button.click();

    const toast = page.getByRole('alert');
    await expect(toast).toContainText('Não foi possível sair');
    await expect(toast).toContainText('Sua sessão continua ativa.');
    await expect(button).toBeEnabled();
    await expect(page).toHaveURL('/home');
  });

  test('never follows a sign-out address that is not http or https', async ({ page }) => {
    await answerSession(
      page,
      signedIn({ ...SESSION, identityProviderLogoutUrl: "javascript:document.title='pwned'" }),
    );
    await answerSignOut(page, { status: 204 });
    await page.goto('/home');

    await page
      .getByRole('region', { name: 'Sua sessão' })
      .getByRole('button', { name: 'Sair' })
      .click();

    await expect(page).toHaveURL('/');
    await expect(page).not.toHaveTitle('pwned');
  });

  test('offers the account menu to the keyboard', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedIn());
    const signOuts = await answerSignOut(page, { status: 204 });
    await page.goto('/home');
    const trigger = page.getByRole('button', { name: 'Menu da conta' });

    await trigger.focus();
    await page.keyboard.press('Enter');
    await expect(trigger).toHaveAttribute('aria-expanded', 'true');
    await expect(page.locator('.dropdown-menu').getByText(SESSION.identityId)).toBeVisible();

    await page.keyboard.press('Escape');
    await expect(trigger).toHaveAttribute('aria-expanded', 'false');
    await expect(trigger).toBeFocused();

    await page.keyboard.press('Enter');
    await page.keyboard.press('ArrowDown');
    await expect(
      page.locator('.dropdown-menu').getByRole('button', { name: 'Sair' }),
    ).toBeFocused();
    await page.keyboard.press('Enter');

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await answerSession(page, signedIn());
    await page.goto('/home');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await page.getByRole('button', { name: 'Menu da conta' }).click();

    await expectAccessible(page);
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
