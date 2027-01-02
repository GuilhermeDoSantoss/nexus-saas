/**
 * As páginas que uma pessoa recebe quando o endereço que abriu não pode ser atendido: ele não
 * existe, o login falhou, ou a aplicação está indisponível.
 *
 * Aqui o build serve cada documento pelo próprio nome; a aplicação não dá endereço a eles e os
 * envia no lugar de uma recusa (tests/e2e/runtime/sign-in.spec.js prova essa parte, e a escolha
 * entre uma página e JSON é provada pelas suítes do backend). O que se prova aqui é o documento:
 * ele diz o que aconteceu e o que fazer, as saídas dele levam aonde dizem, e ele não depende de
 * mais nada, já que é mostrado quando algo já está errado. O teclado e as larguras estão em
 * keyboard.spec.js e responsive.spec.js, com as outras páginas.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';

const SIGN_IN = '/oauth2/authorization/keycloak';

/** O que a aplicação troca pelo identificador da requisição antes de enviar a página. */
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
      // O código só é pedido onde ele está na página, e o contrário também.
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
     * Os arquivos da página podem ser recusados pelo mesmo limite, ou perdidos na mesma
     * indisponibilidade, de que a página trata.
     */
    test('still says it when none of its files arrives', async ({ page }) => {
      await page.route('**/assets/**', (route) => route.abort());
      await page.goto(path);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(title);
      await expect(page.getByRole('main')).toContainText(says);
      for (const [label] of ways) {
        await expect(page.getByRole('link', { name: label })).toBeVisible();
      }
      // O símbolo acima do título tem um tamanho próprio: sem os estilos ele encheria a tela e
      // empurraria a mensagem para fora dela.
      const symbol = await page.locator('main svg').boundingBox();
      expect(symbol?.width).toBe(24);
    });
  });
}

/**
 * A página toma o lugar da que foi pedida, endereço incluído, e o endereço pode terminar em um
 * convite (`/invitation#token=...`): uma parte que o servidor nunca vê e que um link para "o mesmo
 * endereço" descarta. Por isso tentar de novo é recarregar, o que a mantém, e nada na página pode
 * oferecer continuar neste endereço de outro jeito nem mudar o fragmento dele.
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
