/**
 * A interface construída e servida pela aplicação de verdade, com o provedor de identidade de
 * verdade (o ambiente do Compose). Nada é simulado aqui: estes cenários provam a entrega que os
 * outros projetos não podem provar, ou seja, que as páginas empacotadas carregam sob a política de
 * segurança de conteúdo que a aplicação envia, e que a entrada, a sessão e a saída funcionam de
 * ponta a ponta em um navegador.
 *
 * Condições: o ambiente está no ar (`docker compose up --detach --build --wait`) e a senha da
 * pessoa sintética do realm local está em NEXUS_SYNTHETIC_USER_PASSWORD (ela fica no `.env`; veja
 * ../support/sign-in.js).
 *
 * Os cenários dividem uma conta no provedor de identidade, então o projeto os roda um por vez (veja
 * playwright.config.js) e cada um começa em um navegador sem cookies.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { ANA, arrival, finishSignIn, signIn } from '../support/sign-in.js';

/** As páginas que exigem entrada, pelo endereço em que a aplicação serve cada uma. */
const INTERNAL_PAGES = [
  '/home',
  '/organizations',
  '/new-organization',
  '/overview?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/projects?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/project?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d&project=d1000000-0000-4000-8000-000000000001',
  '/members?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/plan?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  '/checkout?organization=7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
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
    // A imagem traz a página pública inteira, e não uma versão antiga da entrada: as cinco seções e
    // a chamada final, cada uma com o próprio título.
    await expect(page.getByRole('heading', { level: 2 })).toHaveCount(6);
    // A fonte é o último arquivo a chegar; com ela em uso, todos os arquivos já foram pedidos.
    await page.evaluate(() => document.fonts.ready);
    expect(files.length).toBeGreaterThan(0);
    for (const file of files) {
      expect(file.status(), file.url()).toBe(200);
      expect(file.headers()['cache-control'], file.url()).toContain('immutable');
    }
    expect(await page.evaluate(() => document.fonts.check('16px "Inter Variable"'))).toBe(true);
    // Com `nosniff`, uma imagem entregue sem o tipo dela não aparece.
    const screens = files.filter((file) => file.url().endsWith('.webp'));
    expect(screens.length).toBeGreaterThan(0);
    for (const screen of screens) {
      expect(screen.headers()['content-type'], screen.url()).toBe('image/webp');
    }
    await expectAccessible(page);
    // Nenhum recurso bloqueado, nenhuma violação da política, nenhuma requisição com falha e nenhum
    // erro sem tratamento.
    console.expectClean();
  });

  for (const path of INTERNAL_PAGES) {
    test(`a visitor without a session who opens ${path.split('?')[0]} is sent to the entry page`, async ({
      page,
    }) => {
      const answer = await page.goto(path);

      // A página é um arquivo estático, entregue a qualquer um sob a política; o que ela mostra
      // depende da sessão, e quem recusa um visitante é a API.
      expect(answer?.status()).toBe(200);
      expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
      await expect(page).toHaveURL(/\/$/);
      await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
      // Não é anunciada como sessão expirada: este visitante nunca teve uma.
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
      '/checkout.html',
      '/audit.html',
      '/settings.html',
      '/invitation.html',
      '/not-found.html',
      '/sign-in-failed.html',
      '/unavailable.html',
      '/styleguide',
      '/styleguide.html',
    ]) {
      const response = await request.get(path, { maxRedirects: 0 });
      expect(response.status(), path).toBeGreaterThanOrEqual(400);
      expect(await response.text(), path).not.toContain('<!doctype html>');
    }
  });
});

test.describe('pages of a refusal, sent in the place of what was asked for', () => {
  test('an address that does not exist is a page that leads back to the start', async ({
    page,
  }) => {
    const answer = await page.goto('/organizacoes?view=list');

    // O endereço continua na tela e a situação é a que um programa recebe: 401, porque a aplicação
    // não conta a um visitante quais endereços existem.
    await expect(page).toHaveURL(/\/organizacoes\?view=list$/);
    expect(answer?.status()).toBe(401);
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    expect(answer?.headers()['cache-control']).toContain('no-store');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Página não encontrada');
    // Os arquivos dela chegaram sob aquela política: a fonte é o último deles.
    await page.evaluate(() => document.fonts.ready);
    expect(await page.evaluate(() => document.fonts.check('16px "Inter Variable"'))).toBe(true);
    await expectAccessible(page);

    await page.getByRole('link', { name: 'Ir para o início' }).click();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
  });

  /**
   * O que uma pessoa encontra ao voltar com uma entrada que não está mais pendente: o "voltar" do
   * navegador depois de entrar, um formulário aberto por tempo demais, um endereço guardado no
   * histórico.
   */
  test('a sign-in that cannot be finished is a page from which the person signs in', async ({
    page,
  }) => {
    const answer = await page.goto(
      '/login/oauth2/code/keycloak?state=not-pending&code=already-used',
    );

    expect(answer?.status()).toBe(401);
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não foi possível concluir a entrada',
    );
    // O código para informar ao suporte é o identificador desta mesma requisição.
    await expect(page.locator('.nx-code')).toHaveText(answer?.headers()['x-correlation-id'] ?? '');
    await expect(page.getByRole('main')).not.toContainText('already-used');
    await expectAccessible(page);

    await page.getByRole('link', { name: 'Entrar novamente' }).click();
    await finishSignIn(page);
    await expect(page.getByRole('button', { name: `Menu da conta de ${ANA.name}` })).toBeVisible();

    // Com sessão, um endereço que não existe e um retorno antigo da entrada levam ao início de quem
    // tem sessão: nenhuma das duas recusas a encerrou.
    for (const [address, title] of [
      ['/endereco-antigo', 'Página não encontrada'],
      [
        '/login/oauth2/code/keycloak?state=not-pending&code=already-used',
        'Não foi possível concluir a entrada',
      ],
    ]) {
      await page.goto(address);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(title);
      await page.getByRole('link', { name: 'Ir para o início' }).click();
      // Não só o menu da conta: a página de início já o tem, e ainda está saindo para a página que
      // escolheu. O endereço seguinte seria pedido no meio disso.
      await arrival(page);
      await expect(
        page.getByRole('button', { name: `Menu da conta de ${ANA.name}` }),
      ).toBeVisible();
    }
  });
});

test.describe('sign-in, session and sign-out with the identity provider', () => {
  test('the page that asks for the password speaks Portuguese and looks like the product', async ({
    page,
  }) => {
    /** @type {string[]} */
    const refused = [];
    page.on('response', (response) => {
      if (response.status() >= 400) {
        refused.push(response.url());
      }
    });

    await page.goto('/');
    await page.getByRole('link', { name: 'Entrar' }).first().click();
    await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/auth/);

    // O provedor carregou o tema do produto: idioma, textos, folha de estilo e fontes.
    await expect(page.locator('html')).toHaveAttribute('lang', 'pt-BR');
    await expect(page).toHaveTitle('Entrar no Nexus');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Entrar no Nexus');
    await expect(page.getByLabel('Nome de usuário ou e-mail')).toBeFocused();
    await expect(page.getByLabel('Senha', { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Entrar' })).toHaveCSS(
      'background-color',
      'rgb(31, 75, 240)',
    );
    expect(
      await page.evaluate(async () => {
        await document.fonts.ready;
        return [...document.fonts]
          .filter(({ status }) => status === 'loaded')
          .map(({ family }) => family.replaceAll('"', ''));
      }),
    ).toEqual(expect.arrayContaining(['Inter Variable', 'Sora Variable']));
    expect(refused).toEqual([]);
    await expectAccessible(page);
  });

  test('a person signs in, is recognized by name, and signing out ends both sessions', async ({
    page,
    baseURL,
  }) => {
    // A entrada termina na página que o início escolheu para esta pessoa, seja qual for.
    await signIn(page);

    // A lista de organizações, carregada sob observação: a própria entrada passou pelas páginas do
    // provedor, cujo console não é nosso para conferir.
    const console = watchConsole(page);
    const answer = await page.goto('/organizations');
    expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
    // O nome que o provedor enviou, mostrado pelo cabeçalho: o contrato da sessão o traz.
    const accountMenu = page.getByRole('button', { name: `Menu da conta de ${ANA.name}` });
    await expect(accountMenu).toBeVisible();
    await expectAccessible(page);
    console.expectClean();

    // Os tokens ficam no servidor: a página não guarda nada no armazenamento do navegador, e o
    // cookie de sessão não pode ser lido por script.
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

    // A página de entrada reconhece a sessão e oferece a volta em vez de uma segunda entrada.
    await page.goto('/');
    await expect(page.getByRole('link', { name: 'Ir para o início' }).first()).toHaveAttribute(
      'href',
      '/home',
    );

    // A saída: a sessão local termina pela API, e o navegador vai ao provedor, que pede confirmação
    // porque a aplicação não envia token nenhum junto.
    await page.goto('/organizations');
    await page.getByRole('button', { name: `Menu da conta de ${ANA.name}` }).click();
    await page.locator('.nx-account-menu').getByRole('button', { name: 'Sair' }).click();
    await expect(page).toHaveURL(/\/realms\/nexus\/protocol\/openid-connect\/logout/);
    await page.locator('#kc-logout').click();
    await page.waitForURL(`${baseURL}/`);
    await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();

    // As duas sessões terminaram: uma página interna não abre mais, e a entrada seguinte pede a
    // senha outra vez em vez de atravessar o provedor direto.
    await page.goto('/organizations');
    await expect(page).toHaveURL(/\/$/);
    await page.getByRole('link', { name: 'Entrar' }).first().click();
    await expect(page.locator('#kc-login')).toBeVisible();
  });
});
