/**
 * The pages a person receives when the address they opened cannot be answered: it does not exist,
 * the sign-in failed, or the application is unavailable.
 *
 * The build serves each document at its own name here; the application gives them no address and
 * sends them in the place of a refusal (tests/e2e/runtime/sign-in.spec.js proves that part, and
 * the choice between a page and JSON is proved by the backend's suites). What is proved here is the
 * document: it says what happened and what to do, its ways out lead where they say, and it depends
 * on nothing else, since it is shown when something is already wrong. The keyboard and the widths
 * are in keyboard.spec.js and responsive.spec.js, with the other pages.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';

const SIGN_IN = '/oauth2/authorization/keycloak';

/** What the application replaces with the identifier of the request before sending the page. */
const SUPPORT_CODE_MARK = '{{supportCode}}';

const PAGES = [
  {
    path: '/not-found',
    title: 'Página não encontrada',
    says: 'Este endereço não existe ou não pode ser aberto.',
    ways: [['Ir para o início', '/home']],
    supportCode: false,
  },
  {
    path: '/sign-in-failed',
    title: 'Não foi possível concluir a entrada',
    says: 'quando o pedido de entrada expira, é cancelado ou já foi usado, quando a sessão anterior terminou ou quando o serviço de entrada está indisponível.',
    ways: [
      ['Entrar novamente', SIGN_IN],
      ['Ir para o início', '/home'],
    ],
    supportCode: true,
  },
  {
    path: '/unavailable',
    title: 'O Nexus não conseguiu atender agora',
    says: 'O serviço está indisponível ou recebeu pedidos demais em pouco tempo. Aguarde alguns instantes e atualize a página.',
    ways: [['Ir para o início', '/home']],
    supportCode: true,
  },
];

for (const { path, title, says, ways, supportCode } of PAGES) {
  test.describe(`error page ${path}`, () => {
    test('says what happened and offers the ways out', async ({ page }) => {
      const console = watchConsole(page);
      await page.goto(path);

      await expect(page).toHaveTitle(`${title} · Nexus`);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(title);
      const main = page.getByRole('main');
      await expect(main).toContainText(says);
      await expect(main.getByRole('link')).toHaveText(ways.map(([label]) => label));
      for (const [label, address] of ways) {
        await expect(main.getByRole('link', { name: label })).toHaveAttribute('href', address);
      }
      // The code is asked for only where it is on the page, and the other way round.
      await expect(main.getByText(SUPPORT_CODE_MARK)).toHaveCount(supportCode ? 1 : 0);
      await expect(main.getByText('informe o código de suporte')).toHaveCount(supportCode ? 1 : 0);
      await expect(page.locator('meta[name="robots"]')).toHaveAttribute('content', 'noindex');
      await expectAccessible(page);
      console.expectClean();
    });

    test('asks the server for nothing but its style, its symbol and its typeface', async ({
      page,
    }) => {
      const requested = [];
      page.on('request', (request) => requested.push(new URL(request.url()).pathname));

      await page.goto(path);
      await page.evaluate(() => document.fonts.ready);

      await expect(page.locator('script')).toHaveCount(0);
      expect(requested.filter((address) => !address.startsWith('/assets/'))).toEqual([path]);
      expect(requested.filter((address) => address.endsWith('.js'))).toEqual([]);
    });

    /**
     * The files of the page can be refused by the very limit, or lost in the very outage, that the
     * page is about.
     */
    test('still says it when none of its files arrives', async ({ page }) => {
      await page.route('**/assets/**', (route) => route.abort());
      await page.goto(path);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(title);
      await expect(page.getByRole('main')).toContainText(says);
      for (const [label] of ways) {
        await expect(page.getByRole('link', { name: label })).toBeVisible();
      }
      // The symbol above the title has a size of its own: without the styles it would fill the
      // screen and push the message out of it.
      const symbol = await page.locator('main svg').boundingBox();
      expect(symbol?.width).toBe(24);
    });
  });
}

/**
 * The page takes the place of the one that was asked for, address included, and the address may
 * end in an invitation (`/invitation#token=...`): a part the server never sees and a link to "the
 * same address" drops. So trying again is reloading, which keeps it, and nothing on the page may
 * offer to stay at this address in another way or change its fragment.
 */
test('the address, invitation included, survives the page and trying again', async ({ page }) => {
  const address = '/unavailable?view=list#token=marker-of-the-invitation';
  await page.goto(address);

  const targets = await page
    .getByRole('link')
    .evaluateAll((links) => links.map((link) => link.getAttribute('href')));
  expect(targets).toEqual(['/home', '/home']);

  await page.reload();
  const { pathname, search, hash } = new URL(page.url());
  expect(pathname + search + hash).toBe(address);
});
