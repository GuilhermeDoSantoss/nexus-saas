/**
 * O cabeçalho das páginas internas, exercitado na lista de organizações: a troca de organização, o
 * menu da conta e a saída, com o mouse e com o teclado. As respostas do backend são simuladas
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  LUME,
  SESSION,
  VERTICE,
  answerSignOut,
  problem,
  signedInWith,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { simulateOverview } from '../support/overview.js';

const ACCOUNT_MENU = `Menu da conta de ${SESSION.displayName}`;

/**
 * Abre o menu da conta e devolve o botão "Sair" dentro dele.
 *
 * O botão é encontrado pelo lugar no documento, e não pelo papel: o menu fecha quando um item é
 * acionado, e uma busca por papel não vê mais um botão que não é exibido, enquanto os testes ainda
 * precisam ler o estado dele (ocupado, desabilitado) depois do acionamento.
 */
async function openAccountMenu(page) {
  await page.getByRole('button', { name: ACCOUNT_MENU }).click();
  const signOut = page.locator('.nx-account-menu button.dropdown-item');
  await expect(signOut).toHaveText('Sair');
  await expect(signOut).toBeVisible();
  return signOut;
}

test.describe('application header', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('names the organization on screen and lists the others, each a link to its page', async ({
    page,
  }) => {
    const console = watchConsole(page);
    await signedInWith(page);
    await simulateOverview(page, AURORA);
    await page.goto(`/overview?organization=${AURORA.id}`);

    const trigger = page.getByRole('button', { name: `Organização atual: ${AURORA.name}` });
    await expect(trigger).toHaveAttribute('aria-expanded', 'false');
    await trigger.click();
    await expect(trigger).toHaveAttribute('aria-expanded', 'true');

    const menu = page.locator('.nx-org-switcher__menu');
    const entries = menu.locator('.nx-org-switcher__item');
    await expect(entries).toHaveCount(3);
    await expect(entries.nth(0)).toHaveAttribute('aria-current', 'true');
    await expect(entries.nth(0)).toContainText('Proprietário');
    await expect(entries.nth(1)).toHaveAttribute('href', `/overview?organization=${LUME.id}`);
    await expect(entries.nth(1)).not.toHaveAttribute('aria-current');
    await expect(entries.nth(1)).toContainText('Gestor');
    await expect(entries.nth(2)).toContainText('Leitor · Suspensa');
    await expect(menu.getByRole('link', { name: 'Ver todas as organizações' })).toHaveAttribute(
      'href',
      '/organizations',
    );
    await expect(menu.getByRole('link', { name: 'Nova organização' })).toHaveAttribute(
      'href',
      '/new-organization',
    );
    console.expectClean();
  });

  test('choosing another organization opens the page of that organization', async ({ page }) => {
    await signedInWith(page);
    await simulateOverview(page, AURORA);
    await simulateOverview(page, LUME);
    await page.goto(`/overview?organization=${AURORA.id}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);

    await page.getByRole('button', { name: `Organização atual: ${AURORA.name}` }).click();
    await page.locator('.nx-org-switcher__item', { hasText: LUME.name }).click();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(LUME.name);
    await expect(
      page.getByRole('button', { name: `Organização atual: ${LUME.name}` }),
    ).toBeVisible();
  });

  test('names no organization on a page that shows none', async ({ page }) => {
    await signedInWith(page);
    await page.goto('/organizations');

    await page.getByRole('banner').getByRole('button', { name: 'Organizações' }).click();

    await expect(page.locator('.nx-org-switcher__item[aria-current]')).toHaveCount(0);
    await expect(page.locator('.nx-org-switcher__item')).toHaveCount(3);
  });

  test('leaves room for the name of the organization on the smallest phone', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 640 });
    await signedInWith(page);
    await simulateOverview(page, AURORA);
    await page.goto(`/overview?organization=${AURORA.id}`);

    // O nome cabe inteiro: cortado, duas organizações parecidas ficariam iguais no cabeçalho.
    const name = page
      .getByRole('button', { name: `Organização atual: ${AURORA.name}` })
      .getByText(AURORA.name);
    await expect(name).toBeVisible();
    expect(
      await name.evaluate(({ scrollWidth, clientWidth }) => scrollWidth - clientWidth),
    ).toBeLessThanOrEqual(0);
    // A marca vira só o símbolo, e o link dela continua dizendo o nome do produto.
    await expect(page.getByRole('link', { name: 'Nexus, página inicial' })).toBeVisible();
  });

  test('offers the switcher to the keyboard', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await signedInWith(page);
    await simulateOverview(page, LUME);
    await page.goto('/organizations');
    const trigger = page.getByRole('banner').getByRole('button', { name: 'Organizações' });

    await trigger.focus();
    await page.keyboard.press('Enter');
    await expect(trigger).toHaveAttribute('aria-expanded', 'true');
    await page.keyboard.press('Escape');
    await expect(trigger).toHaveAttribute('aria-expanded', 'false');
    await expect(trigger).toBeFocused();

    await page.keyboard.press('Enter');
    await page.keyboard.press('ArrowDown');
    await expect(page.locator('.nx-org-switcher__item').nth(0)).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await expect(page.locator('.nx-org-switcher__item').nth(1)).toBeFocused();
    await page.keyboard.press('Enter');

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
  });

  test('keeps a long organization name inside the header on a narrow screen', async ({ page }) => {
    const long = { ...AURORA, name: 'Associação Brasileira de Engenharia de Software Aplicada' };
    await signedInWith(page, { organizations: [long] });
    await simulateOverview(page, long);
    await page.setViewportSize({ width: 360, height: 800 });
    await page.goto(`/overview?organization=${long.id}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(long.name);

    const layout = await page.evaluate(() => {
      const root = document.documentElement;
      const account = document.querySelector('.nx-account-trigger').getBoundingClientRect();
      return {
        scroll: root.scrollWidth - root.clientWidth,
        accountRight: account.right,
        width: root.clientWidth,
      };
    });
    expect(layout.scroll, 'horizontal scrolling').toBeLessThanOrEqual(0);
    expect(layout.accountRight, 'the account menu stays on screen').toBeLessThanOrEqual(
      layout.width,
    );
    // O nome inteiro continua sendo o que a tecnologia assistiva lê.
    await expect(
      page.getByRole('button', { name: `Organização atual: ${long.name}` }),
    ).toBeVisible();
  });

  test('shows who is signed in, by the recorded name and by the platform identity', async ({
    page,
  }) => {
    await signedInWith(page);
    await page.goto('/organizations');

    await openAccountMenu(page);

    const menu = page.locator('.nx-account-menu');
    await expect(menu).toContainText('Conectado como');
    await expect(menu).toContainText(SESSION.displayName);
    await expect(menu).toContainText(SESSION.identityId);
  });

  test('writes a name with markup as text', async ({ page }) => {
    const console = watchConsole(page);
    const hostile = '<img src=x onerror="document.title=\'pwned\'">';
    await signedInWith(page, {
      session: { ...SESSION, displayName: hostile },
      organizations: [{ ...AURORA, name: hostile }],
    });
    await page.goto('/organizations');

    await page.getByRole('button', { name: `Menu da conta de ${hostile}` }).click();

    await expect(page.locator('.nx-account-menu__name')).toHaveText(hostile);
    await expect(page.getByRole('link', { name: hostile })).toBeVisible();
    await expect(page.locator('header img:not(.nx-brand__mark), main img')).toHaveCount(0);
    await expect(page).toHaveTitle('Suas organizações · Nexus');
    console.expectClean();
  });

  test('still offers the menu to a person whose provider informed no name', async ({ page }) => {
    await signedInWith(page, { session: { ...SESSION, displayName: null } });
    await page.goto('/organizations');

    await page.getByRole('button', { name: 'Menu da conta', exact: true }).click();

    await expect(page.locator('.nx-account-menu__name')).toHaveText('Sua conta');
  });

  test('signs out with the CSRF token and then leaves through the identity provider', async ({
    page,
  }) => {
    await signedInWith(page);
    const signOuts = await answerSignOut(page, { status: 204 });
    await page.goto('/organizations');

    await (await openAccountMenu(page)).click();

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
    expect(signOuts[0].method()).toBe('POST');
    expect(signOuts[0].headers()['x-xsrf-token']).toBe(CSRF_TOKEN);
  });

  test('sends one sign-out for repeated activations', async ({ page }) => {
    await signedInWith(page);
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
    await page.goto('/organizations');
    const button = await openAccountMenu(page);

    await button.click();
    await expect(button).toBeDisabled();
    await expect(button).toHaveAttribute('aria-busy', 'true');
    await button.dispatchEvent('click');
    release();

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('says so when the sign-out fails, and keeps the person on the page', async ({ page }) => {
    await signedInWith(page);
    await answerSignOut(page, problem(503, 'platform.dependency_unavailable'));
    await page.goto('/organizations');

    await (await openAccountMenu(page)).click();

    const toast = page.getByRole('alert');
    await expect(toast).toContainText('Não foi possível sair');
    await expect(toast).toContainText('Sua sessão pode continuar ativa neste navegador.');
    await expect(page).toHaveURL('/organizations');
    // "Sair" fica escondido de novo com o menu, então o controle que abre o menu recebe o foco: ele
    // não fica no documento.
    await expect(
      page.getByRole('button', { name: `Menu da conta de ${SESSION.displayName}` }),
    ).toBeFocused();
    // A saída volta a funcionar depois que a falha passa.
    await expect(await openAccountMenu(page)).toBeEnabled();
  });

  test('never follows a sign-out address that is not http or https', async ({ page }) => {
    await signedInWith(page, {
      session: { ...SESSION, identityProviderLogoutUrl: "javascript:document.title='pwned'" },
    });
    await answerSignOut(page, { status: 204 });
    await page.goto('/organizations');

    await (await openAccountMenu(page)).click();

    await expect(page).toHaveURL('/');
    await expect(page).not.toHaveTitle('pwned');
  });

  test('offers the account menu to the keyboard', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await signedInWith(page);
    const signOuts = await answerSignOut(page, { status: 204 });
    await page.goto('/organizations');
    const trigger = page.getByRole('button', { name: ACCOUNT_MENU });

    await trigger.focus();
    await page.keyboard.press('Enter');
    await expect(trigger).toHaveAttribute('aria-expanded', 'true');
    await expect(page.locator('.nx-account-menu').getByText(SESSION.identityId)).toBeVisible();

    await page.keyboard.press('Escape');
    await expect(trigger).toHaveAttribute('aria-expanded', 'false');
    await expect(trigger).toBeFocused();

    await page.keyboard.press('Enter');
    await page.keyboard.press('ArrowDown');
    await expect(
      page.locator('.nx-account-menu').getByRole('button', { name: 'Sair' }),
    ).toBeFocused();
    await page.keyboard.press('Enter');

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('has no accessibility problem with the switcher open', async ({ page }) => {
    await signedInWith(page);
    await page.goto(`/overview?organization=${VERTICE.id}`);
    await page.getByRole('button', { name: `Organização atual: ${VERTICE.name}` }).click();
    await expect(page.locator('.nx-org-switcher__menu')).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem with the account menu open', async ({ page }) => {
    await signedInWith(page);
    await page.goto('/organizations');
    await openAccountMenu(page);

    await expectAccessible(page);
  });
});
