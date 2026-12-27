/**
 * The organizations of the signed-in person (`/organizations`): the list, the suspended one, the
 * empty state and the failures. The backend answers are simulated (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  LUME,
  VERTICE,
  answerOrganizations,
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';

test.describe('organizations page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('lists each organization with the role of the person, as a link to its page', async ({
    page,
  }) => {
    const console = watchConsole(page);
    await signedInWith(page);

    await page.goto('/organizations');

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
    const entries = page.getByRole('list', { name: 'Suas organizações' }).getByRole('listitem');
    await expect(entries).toHaveCount(3);
    await expect(entries.nth(0).getByRole('link', { name: AURORA.name })).toHaveAttribute(
      'href',
      `/overview?organization=${AURORA.id}`,
    );
    await expect(entries.nth(0)).toContainText('Proprietário');
    await expect(entries.nth(0)).toContainText(AURORA.slug);
    await expect(entries.nth(1).getByRole('link', { name: LUME.name })).toHaveAttribute(
      'href',
      `/overview?organization=${LUME.id}`,
    );
    await expect(entries.nth(1)).toContainText('Gestor');
    await expect(page.locator('#organizations-content')).not.toHaveAttribute('aria-busy');
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Nova organização' }),
    ).toHaveAttribute('href', '/new-organization');
    console.expectClean();
  });

  test('keeps a suspended organization in the list, labelled and explained', async ({ page }) => {
    await signedInWith(page);

    await page.goto('/organizations');

    const suspended = page.getByRole('listitem').filter({ hasText: VERTICE.name });
    await expect(suspended).toContainText('Suspensa');
    await expect(suspended).toContainText(
      'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão.',
    );
    await expect(suspended.getByRole('link', { name: VERTICE.name })).toHaveAttribute(
      'href',
      `/overview?organization=${VERTICE.id}`,
    );
    // The active ones carry no such label.
    await expect(page.getByRole('listitem').filter({ hasText: AURORA.name })).not.toContainText(
      'Suspensa',
    );
  });

  test('stays on the list for a person with a single organization', async ({ page }) => {
    await signedInWith(page, { organizations: [AURORA] });

    await page.goto('/organizations');

    await expect(page.getByRole('listitem').filter({ hasText: AURORA.name })).toBeVisible();
    await expect(page).toHaveURL('/organizations');
  });

  test('the whole entry opens the organization', async ({ page }) => {
    await signedInWith(page);
    await page.route(`**/app/api/v1/organizations/${LUME.id}`, (route) =>
      route.fulfill({ json: LUME }),
    );
    await page.goto('/organizations');

    // The lower right corner of the entry, far from the words of the link: the entry is one
    // target, and a click anywhere in it is a click on the link that covers it.
    const entry = page.getByRole('listitem').filter({ hasText: LUME.name });
    const box = await entry.boundingBox();
    await entry.click({ position: { x: box.width - 12, y: box.height - 8 } });

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
  });

  test('says what to do when the person belongs to no organization', async ({ page }) => {
    await signedInWith(page, { organizations: [] });

    await page.goto('/organizations');

    await expect(
      page.getByRole('heading', {
        level: 2,
        name: 'Você ainda não participa de nenhuma organização',
      }),
    ).toBeVisible();
    await expect(page.getByText('abra o link do convite')).toBeVisible();
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Criar organização' }),
    ).toHaveAttribute('href', '/new-organization');
    await expect(page.getByRole('list', { name: 'Suas organizações' })).toHaveCount(0);
  });

  test('shows a skeleton until the list answers', async ({ page }) => {
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    await answerSession(page, signedIn());
    await page.route('**/app/api/v1/organizations', async (route) => {
      await held;
      await route.fulfill({ json: { items: [AURORA] } });
    });

    await page.goto('/organizations');

    await expect(page.getByRole('status')).toHaveText('Carregando suas organizações');
    await expect(page.locator('#organizations-content')).toHaveAttribute('aria-busy', 'true');
    release();
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
    await expect(page.getByRole('status')).toHaveCount(0);
  });

  test('explains a failure of the list and loads it again on retry', async ({ page }) => {
    await answerSession(page, signedIn());
    let answer = problem(
      503,
      'platform.dependency_unavailable',
      'c0ffee00-0000-4000-8000-000000000002',
    );
    await page.route('**/app/api/v1/organizations', (route) =>
      route.fulfill(Array.isArray(answer) ? { json: { items: answer } } : answer),
    );

    await page.goto('/organizations');

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      'Serviço temporariamente indisponível',
    );
    await expect(alert).toContainText('c0ffee00-0000-4000-8000-000000000002');

    answer = [AURORA];
    await page.getByRole('button', { name: 'Tentar novamente' }).click();

    await expect(page.getByRole('listitem').filter({ hasText: AURORA.name })).toBeVisible();
  });

  test('sends a visitor without a session to the entry page, asking for no organization', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    const organizations = await answerOrganizations(page, [AURORA]);

    await page.goto('/organizations');

    await expect(page).toHaveURL('/');
    expect(organizations.count()).toBe(0);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto('/organizations');

    await expect(page).toHaveURL('/?session=expired');
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await signedInWith(page);
    await page.goto('/organizations');
    await expect(page.getByRole('list', { name: 'Suas organizações' })).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem in the empty state', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    await page.goto('/organizations');
    await expect(page.getByRole('heading', { level: 2 })).toBeVisible();

    await expectAccessible(page);
  });
});

test.describe('organizations page without JavaScript', () => {
  test.use({ javaScriptEnabled: false });

  test('says that JavaScript is needed instead of staying blank', async ({ page }) => {
    await page.goto('/organizations');

    await expect(page.getByRole('alert')).toContainText('O Nexus precisa de JavaScript');
  });
});
