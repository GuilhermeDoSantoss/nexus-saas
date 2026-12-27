/**
 * Entry page (`/`): what a visitor sees and where the calls to action lead, for each session
 * state. The backend answers are simulated (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';

const SIGN_IN = '/oauth2/authorization/keycloak';

test.describe('entry page', () => {
  test('presents the product and starts the sign-in at the backend', async ({ page }) => {
    const console = watchConsole(page);
    const session = await answerSession(page, signedOut());

    await page.goto('/');

    await expect(page).toHaveTitle(/Nexus/);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Projetos e tarefas da sua empresa em um só lugar',
    );
    const actions = page.getByRole('link', { name: 'Entrar' });
    await expect(actions).toHaveCount(2);
    for (const action of await actions.all()) {
      await expect(action).toHaveAttribute('href', SIGN_IN);
    }
    await expect(page.getByRole('heading', { level: 3 })).toHaveText([
      'Cada organização no seu espaço',
      'Papéis e permissões',
      'Histórico de auditoria',
    ]);
    // A browser that never used the application has no session to look for: no API request.
    expect(session.count()).toBe(0);
    console.expectClean();
  });

  test('sends a visitor who is already signed in to the start page', async ({
    page,
    context,
    baseURL,
  }) => {
    const console = watchConsole(page);
    await withCsrfCookie(context, baseURL);
    await answerSession(page, signedIn());

    await page.goto('/');

    const actions = page.getByRole('link', { name: 'Ir para o início' });
    await expect(actions).toHaveCount(2);
    for (const action of await actions.all()) {
      await expect(action).toHaveAttribute('href', '/home');
    }
    await expect(page.getByRole('link', { name: 'Entrar' })).toHaveCount(0);
    console.expectClean();
  });

  test('keeps "Entrar" for a browser whose session is gone', async ({ page, context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    const session = await answerSession(page, sessionExpired());

    await page.goto('/');

    await expect.poll(session.count).toBe(1);
    await expect(page.getByRole('link', { name: 'Entrar' })).toHaveCount(2);
  });

  test('explains why a person was sent back after the session ended', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/?session=expired');

    await expect(page.getByRole('status')).toHaveText(
      'Sua sessão terminou. Entre novamente para continuar de onde parou.',
    );
  });

  test('ignores any other value of the session parameter', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/?session=%3Cimg%20src%3Dx%20onerror%3Dalert(1)%3E');

    await expect(page.getByRole('status')).toHaveCount(0);
    await expect(page.locator('#entry-notice')).toBeEmpty();
  });

  for (const [name, answer] of [
    ['unavailable', problem(503, 'platform.dependency_unavailable')],
    ['rate limited', problem(429, 'rate_limit.exceeded')],
  ]) {
    test(`stays usable when the session request is ${name}`, async ({ page, context, baseURL }) => {
      await withCsrfCookie(context, baseURL);
      const session = await answerSession(page, answer);

      await page.goto('/');

      await expect.poll(session.count).toBe(1);
      await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
        'href',
        SIGN_IN,
      );
      await expect(page.getByRole('alert')).toHaveCount(0);
    });
  }

  test('stays usable when the backend cannot be reached', async ({ page, context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    await page.route('**/app/api/v1/session', (route) => route.abort('connectionrefused'));

    await page.goto('/');

    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
      'href',
      SIGN_IN,
    );
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await answerSession(page, signedOut());
    await page.goto('/?session=expired');
    await expect(page.getByRole('status')).toBeVisible();

    await expectAccessible(page);
  });

  test('offers a skip link as the first keyboard stop', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await answerSession(page, signedOut());
    await page.goto('/');

    await page.keyboard.press('Tab');
    const skip = page.getByRole('link', { name: 'Ir para o conteúdo' });
    await expect(skip).toBeFocused();
    await expect(skip).toBeInViewport();

    await page.keyboard.press('Enter');
    await expect(page.locator('main')).toBeFocused();
  });
});

test.describe('entry page without JavaScript', () => {
  test.use({ javaScriptEnabled: false });

  test('is complete and can start the sign-in', async ({ page }) => {
    await page.goto('/');

    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toHaveAttribute(
      'href',
      SIGN_IN,
    );
  });
});
