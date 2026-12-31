/**
 * Os componentes que trabalham com a API (formulário, estado de erro, lista paginada, sessão
 * encerrada), exercitados em um navegador real na referência do Design System, onde rodam sobre
 * dados mantidos em memória. O que se confere aqui é o que um teste de unidade não vê: foco de
 * verdade, operação pelo teclado de verdade, a árvore de acessibilidade e os estados desenhados.
 *
 * A referência é uma ferramenta de desenvolvimento e não está no build; por isso estes testes a
 * abrem no servidor de desenvolvimento.
 */
import { expectAccessible } from '../support/accessibility.js';
import { problem, SESSION, sessionExpired, signedIn } from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { pressToClose } from '../support/dialogs.js';
import { DEVELOPMENT_URL } from '../support/servers.js';
import { expect, test } from '../support/test.js';

test.use({ baseURL: DEVELOPMENT_URL });

test.beforeEach(async ({ page }) => {
  await page.goto('/styleguide');
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Design System');
});

test.describe('a form that is submitted', () => {
  const form = (page) => page.locator('#sg-form');
  const name = (page) => page.getByRole('textbox', { name: 'Nome do projeto' }).last();
  const outcome = (page) => page.getByLabel('Resposta simulada do servidor');
  const submit = (page) => form(page).getByRole('button', { name: 'Criar projeto' });
  const result = (page) => page.locator('#sg-form-result');

  test('submits once with Enter, shows it is working and announces the result', async ({
    page,
  }) => {
    await name(page).fill('Atlas');
    await name(page).press('Enter');
    // Um segundo Enter com o primeiro envio em andamento.
    await name(page).press('Enter');

    await expect(submit(page)).toBeDisabled();
    await expect(submit(page)).toHaveAttribute('aria-busy', 'true');
    await expect(result(page)).toHaveText('Projeto “Atlas” criado.');
    await expect(submit(page)).toBeEnabled();
    await expect(form(page).getByRole('alert')).toHaveCount(0);
    // O segundo Enter não chegou a nada: um envio foi feito.
    await expect(form(page)).toHaveAttribute('data-submissions', '1');
  });

  test('answers an empty field at once, on the field, without sending', async ({ page }) => {
    await submit(page).click();

    await expect(name(page)).toBeFocused();
    await expect(name(page)).toHaveAttribute('aria-invalid', 'true');
    await expect(name(page)).toHaveAccessibleDescription(
      'Até 150 caracteres. Informe o nome do projeto.',
    );
    await expect(submit(page)).toBeEnabled();
    await expectAccessible(page);

    await name(page).fill('A');
    await expect(name(page)).not.toHaveAttribute('aria-invalid', 'true');
    await expect(name(page)).toHaveAccessibleDescription('Até 150 caracteres.');
  });

  test('shows a field the server refused where it is fixed, keeping what was typed', async ({
    page,
  }) => {
    await name(page).fill('Atlas');
    await outcome(page).selectOption('field');
    await submit(page).click();

    await expect(name(page)).toBeFocused();
    await expect(name(page)).toHaveAttribute('aria-invalid', 'true');
    await expect(name(page)).toHaveAccessibleDescription(
      'Até 150 caracteres. Use de 1 a 150 caracteres.',
    );
    await expect(name(page)).toHaveValue('Atlas');
    // O texto que a API escreveu para quem integra não está na página.
    await expect(form(page)).not.toContainText('size must be');
    await expectAccessible(page);
  });

  test('announces a refusal about the whole form and moves focus to it', async ({ page }) => {
    await name(page).fill('Atlas');
    await outcome(page).selectOption('quota');
    await submit(page).click();

    const alert = form(page).getByRole('alert');
    await expect(alert).toContainText('Limite de projetos do plano atingido');
    await expect(alert).toBeFocused();
    await expect(name(page)).toHaveValue('Atlas');
    await expect(name(page)).not.toHaveAttribute('aria-invalid', 'true');
    await expect(result(page)).toHaveText('');
    await expectAccessible(page);
  });

  test('tells the person to check before repeating a change that got no answer', async ({
    page,
  }) => {
    await name(page).fill('Atlas');
    await outcome(page).selectOption('unknown');
    await submit(page).click();

    const alert = form(page).getByRole('alert');
    await expect(alert).toContainText('Não foi possível confirmar o resultado da operação');
    await expect(alert).toContainText('Consulte a situação atual antes de tentar novamente.');
    await expect(submit(page)).toBeEnabled();

    // A próxima tentativa troca a mensagem em vez de acrescentar outra.
    await outcome(page).selectOption('accepted');
    await submit(page).click();
    await expect(result(page)).toHaveText('Projeto “Atlas” criado.');
    await expect(form(page).getByRole('alert')).toHaveCount(0);
  });
});

test.describe('the error state', () => {
  const section = (page) => page.locator('section[aria-labelledby="sg-errors"]');

  test('offers a retry only for a failure that can end by itself', async ({ page }) => {
    await expect(section(page).getByRole('alert')).toHaveCount(3);
    await expect(section(page).getByRole('heading', { level: 3 })).toHaveText([
      'Sem conexão com o servidor',
      'Você não tem permissão para isso',
      'Algo deu errado do nosso lado',
    ]);
    await expect(page.locator('#sg-error-network').getByRole('button')).toHaveText(
      'Tentar novamente',
    );
    await expect(page.locator('#sg-error-forbidden').getByRole('button')).toHaveCount(0);
    await expect(page.locator('#sg-error-unexpected').getByRole('button')).toHaveText(
      'Tentar novamente',
    );
  });

  test('shows the support code only for the failure support would investigate', async ({
    page,
  }) => {
    await expect(page.locator('#sg-error-unexpected')).toContainText(
      'Código de suporte: 0f8fad5b-d9cb-469f-a165-70867728950e',
    );
    await expect(page.locator('#sg-error-network')).not.toContainText('Código de suporte');
    await expect(page.locator('#sg-error-forbidden')).not.toContainText('Código de suporte');
  });
});

test.describe('a paginated list', () => {
  const list = (page) => page.getByRole('list', { name: 'Projetos do exemplo' });
  const pages = (page) =>
    page.getByRole('navigation', { name: 'Páginas da lista de projetos do exemplo' });
  const previous = (page) => pages(page).getByRole('button', { name: 'Anterior' });
  const next = (page) => pages(page).getByRole('button', { name: 'Próxima' });

  test('walks forward and back with the keyboard, keeping the focus in the control', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    const console = watchConsole(page);

    await expect(list(page).getByRole('listitem')).toHaveText([
      'Implantação do ERP',
      'Portal do fornecedor',
      'Migração do data center',
    ]);
    await expect(pages(page).getByRole('status')).toHaveText('Página 1');
    await expect(previous(page)).toBeDisabled();

    await next(page).focus();
    await page.keyboard.press('Enter');
    // Enquanto a página carrega, nenhuma das direções aceita outro movimento.
    await expect(next(page)).toHaveAttribute('aria-busy', 'true');
    await expect(previous(page)).toBeDisabled();
    await expect(pages(page).getByRole('status')).toHaveText('Página 2');
    await expect(list(page).getByRole('listitem')).toHaveText([
      'Programa de integração',
      'Auditoria de contratos',
      'Aplicativo de campo',
    ]);
    await expect(next(page)).toBeFocused();

    await page.keyboard.press('Enter');
    await expect(pages(page).getByRole('status')).toHaveText('Página 3');
    await expect(list(page).getByRole('listitem')).toHaveText([
      'Revisão do orçamento',
      'Central de atendimento',
    ]);
    // A última página: o botão que foi pressionado não pode mais ser usado, o foco vai para o
    // outro.
    await expect(next(page)).toBeDisabled();
    await expect(previous(page)).toBeFocused();

    await page.keyboard.press('Enter');
    await expect(pages(page).getByRole('status')).toHaveText('Página 2');
    await expect(previous(page)).toBeFocused();
    console.expectClean();
  });

  test('is accessible on every page of the list', async ({ page }) => {
    await expect(list(page).getByRole('listitem')).toHaveCount(3);
    await expectAccessible(page);

    await next(page).click();
    await expect(pages(page).getByRole('status')).toHaveText('Página 2');
    await expectAccessible(page);
  });
});

test.describe('a session that ended', () => {
  const opener = (page) =>
    page
      .locator('section[aria-labelledby="sg-overlays"]')
      .getByRole('button', { name: 'Simular sessão encerrada' });
  const dialog = (page) => page.getByRole('dialog', { name: 'Sua sessão terminou' });
  const result = (page) => page.locator('#sg-session-result');
  const BRUNO = { ...SESSION, identityId: '9d1f3c7a-5b2e-4a86-9c40-7e6d5f4a3b2c' };

  /** A pessoa volta a esta aba depois de entrar, ou não, em outra. */
  const returnToTab = (page) => page.evaluate(() => window.dispatchEvent(new Event('focus')));

  test('sends nothing when the tab gets the focus before any simulation', async ({ page }) => {
    // A página de referência só acompanha sessão quando pedem: ela tem de funcionar sem backend.
    const asked = [];
    await page.route('**/app/api/v1/session', (route) => {
      asked.push(route.request().url());
      return route.fulfill(signedIn(BRUNO));
    });

    await returnToTab(page);
    await page.getByRole('textbox', { name: 'Nome do projeto' }).last().fill('Atlas');

    expect(asked).toHaveLength(0);
    await expect(result(page)).toHaveText('');
  });

  test('is explained in a dialog that offers the sign-in in another tab', async ({ page }) => {
    await opener(page).click();

    await expect(dialog(page)).toBeVisible();
    await expect(dialog(page)).toHaveAttribute('aria-modal', 'true');
    await expect(dialog(page)).toHaveAccessibleDescription(/entre novamente em uma nova aba/);
    const signIn = dialog(page).getByRole('link', { name: 'Entrar em nova aba' });
    await expect(signIn).toBeFocused();
    await expect(signIn).toHaveAttribute('href', '/oauth2/authorization/keycloak');
    await expect(signIn).toHaveAttribute('target', '_blank');
    await expect(signIn).toHaveAttribute('rel', 'noopener');
    await expectAccessible(page);
  });

  test('closes with Escape and returns focus, leaving the page as it was', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await page.getByRole('textbox', { name: 'Nome do projeto' }).last().fill('Atlas');

    await opener(page).focus();
    await page.keyboard.press('Enter');
    await expect(dialog(page).getByRole('link', { name: 'Entrar em nova aba' })).toBeFocused();
    await page.keyboard.press('Escape');

    await expect(dialog(page)).toHaveCount(0);
    await expect(opener(page)).toBeFocused();
    await expect(page.getByRole('textbox', { name: 'Nome do projeto' }).last()).toHaveValue(
      'Atlas',
    );
  });

  test('closes by itself when the same person comes back signed in', async ({ page }) => {
    const console = watchConsole(page);
    await page.route('**/app/api/v1/session', (route) => route.fulfill(signedIn()));
    await opener(page).click();
    await expect(dialog(page)).toBeVisible();

    await returnToTab(page);

    await expect(dialog(page)).toHaveCount(0);
    await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');
    await expect(result(page)).toHaveText('');
    console.expectClean();
  });

  test('leaves the page when somebody else signed in', async ({ page }) => {
    await page.route('**/app/api/v1/session', (route) => route.fulfill(signedIn(BRUNO)));
    await opener(page).click();
    await expect(dialog(page)).toBeVisible();

    await returnToTab(page);

    await expect(result(page)).toHaveText('A página iria para /home.');
  });

  test('leaves the page when somebody else signed in after the dialog was dismissed', async ({
    page,
  }) => {
    // Fechar o diálogo não torna seguro manter a página: ela ainda mostra os dados de quem saiu, e
    // agiria como quem entrou depois.
    await page.route('**/app/api/v1/session', (route) => route.fulfill(signedIn(BRUNO)));
    await opener(page).click();
    await pressToClose(dialog(page), 'Fechar');
    await expect(dialog(page)).toHaveCount(0);

    await returnToTab(page);

    await expect(result(page)).toHaveText('A página iria para /home.');
  });

  test('stays open while nobody signed in, or while the session cannot be read', async ({
    page,
  }) => {
    let answer = sessionExpired();
    const asked = [];
    await page.route('**/app/api/v1/session', (route) => {
      asked.push(route.request().url());
      return route.fulfill(answer);
    });
    await opener(page).click();
    await expect(dialog(page)).toBeVisible();

    await returnToTab(page);
    await expect.poll(() => asked.length).toBe(1);
    await expect(dialog(page)).toBeVisible();

    answer = problem(503, 'platform.dependency_unavailable');
    await returnToTab(page);
    await expect.poll(() => asked.length).toBe(2);
    await expect(dialog(page)).toBeVisible();
    await expect(result(page)).toHaveText('');
  });

  test('takes the person to the entry page when they choose to leave', async ({ page }) => {
    await opener(page).click();

    await dialog(page).getByRole('button', { name: 'Ir para a página de entrada' }).click();

    await expect(result(page)).toHaveText('A página iria para /?session=expired.');
  });
});

test.describe('a session that ended while a dialog of the page is open', () => {
  const pageDialog = (page) => page.getByRole('dialog', { name: 'Novo projeto' });
  const notice = (page) => pageDialog(page).getByRole('alert');
  const field = (page) => pageDialog(page).getByRole('textbox', { name: 'Nome do projeto' });
  const simulate = (page) =>
    pageDialog(page).getByRole('button', { name: 'Simular sessão encerrada' });

  test.beforeEach(async ({ page }) => {
    await page.getByRole('button', { name: 'Abrir diálogo' }).click();
    await expect(field(page)).toBeVisible();
    await field(page).fill('Atlas');
  });

  test('is explained inside that dialog, which keeps what was typed', async ({ page }) => {
    const console = watchConsole(page);

    await simulate(page).click();

    // Um diálogo na tela: um segundo sobre o primeiro tiraria o confinamento de foco dele.
    await expect(page.getByRole('dialog')).toHaveCount(1);
    await expect(notice(page)).toContainText('Sua sessão terminou');
    await expect(notice(page).getByRole('link', { name: 'Entrar em nova aba' })).toBeFocused();
    await expect(field(page)).toHaveValue('Atlas');
    await expectAccessible(page);
    console.expectClean();
  });

  test('keeps the keyboard inside the dialog', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await simulate(page).click();
    await expect(notice(page)).toBeVisible();

    // Duas voltas completas. Depois do último controle o foco sai do documento para a interface do
    // próprio navegador (o elemento ativo passa a ser o body) e volta para dentro do diálogo: o que
    // nunca pode acontecer é um controle da página atrás recebê-lo.
    const visited = [];
    for (let step = 0; step < 14; step += 1) {
      await page.keyboard.press('Tab');
      visited.push(
        await page.evaluate(() => {
          const active = document.activeElement;
          if (active === document.body) {
            return 'browser';
          }
          return active?.closest('.modal')?.id === 'sg-modal'
            ? (active.textContent ?? '').trim() || active.getAttribute('aria-label') || 'field'
            : 'page behind';
        }),
      );
    }

    expect(visited).not.toContain('page behind');
    // As saídas do aviso fazem parte da volta, e são alcançadas de novo depois de sair.
    expect(visited.filter((name) => name === 'Ir para a página de entrada')).toHaveLength(2);
    expect(visited).toContain('Entrar em nova aba');
  });

  test('goes away when the same person comes back signed in, and the dialog closes as usual', async ({
    page,
  }) => {
    await page.route('**/app/api/v1/session', (route) => route.fulfill(signedIn()));
    await simulate(page).click();
    await expect(notice(page)).toBeVisible();
    // O Bootstrap trava a rolagem da página atrás de um diálogo com `overflow: hidden` no body.
    await expect(page.locator('body')).toHaveCSS('overflow', 'hidden');

    await page.evaluate(() => window.dispatchEvent(new Event('focus')));

    await expect(notice(page)).toHaveCount(0);
    await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');
    await expect(simulate(page)).toBeFocused();
    await expect(field(page)).toHaveValue('Atlas');

    await pressToClose(pageDialog(page), 'Cancelar');
    await expect(pageDialog(page)).toHaveCount(0);
    // A página atrás rola de novo: o aviso não deixou nada que mantenha a trava.
    await expect(page.locator('body')).not.toHaveCSS('overflow', 'hidden');
  });

  test('goes away with the dialog, and is a dialog of its own the next time', async ({ page }) => {
    await simulate(page).click();
    await expect(notice(page)).toBeVisible();

    await pressToClose(pageDialog(page), 'Cancelar');
    await expect(pageDialog(page)).toHaveCount(0);
    await expect(page.locator('#sg-modal [role="alert"]')).toHaveCount(0);

    await page
      .locator('section[aria-labelledby="sg-overlays"]')
      .getByRole('button', { name: 'Simular sessão encerrada' })
      .click();
    await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toBeVisible();
  });
});

test.describe('a session that ended while a drawer of the page is still opening', () => {
  const drawer = (page) => page.getByRole('dialog', { name: 'Detalhes da tarefa' });
  const notice = (page) => drawer(page).getByRole('alert');
  const signIn = (page) => notice(page).getByRole('link', { name: 'Entrar em nova aba' });

  /**
   * Abre a gaveta com o aviso e espera o fim da transição, que é quando o Bootstrap a marca como
   * mostrada, passa a manter o teclado dentro dela e toma o foco para ela.
   */
  async function openAndWait(page) {
    await page.getByRole('button', { name: 'Abrir painel com a sessão encerrada' }).click();
    await expect(page.locator('#sg-drawer')).toHaveClass(/(^|\s)show(\s|$)/);
  }

  test('is explained inside the drawer, never as a dialog over it', async ({ page }) => {
    const console = watchConsole(page);

    // O aviso é pedido com a gaveta ainda deslizando, como quando o que ela carrega ao abrir
    // descobre que a sessão se foi.
    await openAndWait(page);

    await expect(drawer(page)).toBeVisible();
    await expect(notice(page)).toContainText('Sua sessão terminou');
    await expect(page.getByRole('dialog')).toHaveCount(1);
    // Antes do corpo da gaveta, que é a parte que uma tela redesenha.
    expect(
      await notice(page).evaluate((element) =>
        element.nextElementSibling?.classList.contains('offcanvas-body'),
      ),
    ).toBe(true);
    // A gaveta terminou de abrir e tomou o foco para si; o caminho de volta o recebe de novo.
    await expect(signIn(page)).toBeFocused();
    await expectAccessible(page);
    console.expectClean();
  });

  test('keeps the keyboard inside the drawer', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await openAndWait(page);
    await expect(signIn(page)).toBeFocused();

    // Duas voltas completas; veja a mesma conferência do diálogo, acima.
    const visited = [];
    for (let step = 0; step < 12; step += 1) {
      await page.keyboard.press('Tab');
      visited.push(
        await page.evaluate(() => {
          const active = document.activeElement;
          if (active === document.body) {
            return 'browser';
          }
          return active?.closest('.offcanvas')?.id === 'sg-drawer'
            ? (active.textContent ?? '').trim() || active.getAttribute('aria-label') || 'drawer'
            : 'page behind';
        }),
      );
    }

    expect(visited).not.toContain('page behind');
    expect(visited.filter((name) => name === 'Fechar painel').length).toBeGreaterThanOrEqual(2);
    expect(visited).toContain('Ir para a página de entrada');
  });

  test('goes away when the same person comes back, and the focus stays in the drawer', async ({
    page,
  }) => {
    await page.route('**/app/api/v1/session', (route) => route.fulfill(signedIn()));
    await openAndWait(page);
    await expect(signIn(page)).toBeFocused();

    await page.evaluate(() => window.dispatchEvent(new Event('focus')));

    await expect(notice(page)).toHaveCount(0);
    await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');
    // O botão que abriu a gaveta está atrás dela: o foco vai para a própria gaveta.
    await expect(drawer(page)).toBeFocused();

    await drawer(page).getByRole('button', { name: 'Fechar painel' }).click();
    await expect(drawer(page)).toHaveCount(0);
  });

  test('leaves with the drawer, and the next one is a dialog of its own', async ({ page }) => {
    await openAndWait(page);
    await expect(notice(page)).toBeVisible();

    await drawer(page).getByRole('button', { name: 'Fechar painel' }).click();
    await expect(drawer(page)).toHaveCount(0);
    await expect(page.locator('#sg-drawer [role="alert"]')).toHaveCount(0);

    await page
      .locator('section[aria-labelledby="sg-overlays"]')
      .getByRole('button', { name: 'Simular sessão encerrada' })
      .click();
    await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toBeVisible();
  });
});
