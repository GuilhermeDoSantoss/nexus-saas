/**
 * O aceite de um convite (`/invitation#token=<token>`): o token nunca viaja em um endereço, abrir o
 * link não aceita nada, e cada recusa diz o que fazer em seguida. As respostas do backend são
 * simuladas (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  INVITATION_TOKEN as TOKEN,
  LUME,
  SESSION,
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
import { simulateOverview } from '../support/overview.js';

const LINK = `/invitation#token=${TOKEN}`;

/** Outro token no formato certo: o primeiro de trás para a frente. */
const OTHER_TOKEN = Array.from(TOKEN).reverse().join('');

/**
 * Muda só o fragmento do endereço, como faz quem cola outro link da mesma página na aba, e espera a
 * página ser carregada de novo: uma mudança de fragmento, sozinha, não carrega nada.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} token o token do link colado
 * @returns {Promise<void>}
 */
async function pasteLinkInSameTab(page, token) {
  const loadedAgain = page.waitForEvent('load');
  await page.evaluate((value) => {
    window.location.hash = `token=${value}`;
  }, token);
  await loadedAgain;
}

/**
 * Responde ao aceite e registra cada requisição que chegou a ele.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object | (() => object)} answer o que o `route.fulfill` recebe
 * @returns {Promise<import('@playwright/test').Request[]>} as requisições, conforme chegam
 */
async function answerAcceptance(page, answer) {
  const requests = [];
  await page.route('**/app/api/v1/invitations/accept', (route) => {
    requests.push(route.request());
    return route.fulfill(typeof answer === 'function' ? answer() : answer);
  });
  return requests;
}

/** Todos os endereços que a página pediu, para provar que o token não está em nenhum. */
function addressesAskedFor(page) {
  const addresses = [];
  page.on('request', (request) => addresses.push(request.url()));
  return addresses;
}

const accepted = (organization = LUME) => ({
  json: { organizationId: organization.id, role: organization.role },
});

test.describe('invitation page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('accepts when the person asks, and opens the organization joined', async ({ page }) => {
    const console = watchConsole(page);
    const addresses = addressesAskedFor(page);
    await signedInWith(page, { organizations: [AURORA, LUME] });
    const acceptances = await answerAcceptance(page, accepted());
    await simulateOverview(page, LUME);

    await page.goto(LINK);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Aceitar convite');
    await expect(page.getByText(`Você entrou como ${SESSION.displayName}`)).toBeVisible();
    // Abrir o link não aceitou nada.
    expect(acceptances).toHaveLength(0);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    await expect(page.getByRole('status').filter({ hasText: 'Convite aceito' })).toContainText(
      `Você agora participa de ${LUME.name} como Gestor.`,
    );
    expect(acceptances).toHaveLength(1);
    expect(acceptances[0].method()).toBe('POST');
    expect(acceptances[0].postDataJSON()).toEqual({ token: TOKEN });
    expect(acceptances[0].headers()['x-xsrf-token']).toBe(CSRF_TOKEN);
    // O token foi no corpo daquela única requisição, e em nenhum endereço.
    expect(addresses.filter((address) => address.includes(TOKEN))).toEqual([]);
    expect(acceptances[0].headers().referer ?? '').not.toContain(TOKEN);
    console.expectClean();
  });

  test('takes the used link out of the history of the tab', async ({ page }) => {
    await signedInWith(page, { organizations: [AURORA, LUME] });
    await answerAcceptance(page, accepted());
    await simulateOverview(page, LUME);
    await page.goto('/organizations');
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    await page.goBack();

    await expect(page).toHaveURL('/organizations');
  });

  test('sends one acceptance for a double activation', async ({ page }) => {
    await signedInWith(page);
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    const acceptances = [];
    await page.route('**/app/api/v1/invitations/accept', async (route) => {
      acceptances.push(route.request());
      await held;
      await route.fulfill(accepted());
    });
    await simulateOverview(page, LUME);
    await page.goto(LINK);
    const button = page.getByRole('button', { name: 'Aceitar convite' });

    await button.click();
    await expect(button).toBeDisabled();
    await expect(button).toHaveAttribute('aria-busy', 'true');
    await button.dispatchEvent('click');
    release();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    expect(acceptances).toHaveLength(1);
  });

  for (const [code, status, title, guidance] of [
    [
      'invitation.not_found',
      404,
      'Não encontramos um convite para a sua conta',
      'o convite foi enviado para outro e-mail',
    ],
    [
      'invitation.not_pending',
      409,
      'Este convite não está mais disponível',
      'Se você já aceitou, a organização está na sua lista.',
    ],
    [
      'invitation.already_member',
      409,
      'Você já participa desta organização',
      'A organização já está na sua lista.',
    ],
    [
      'invitation.inviter_not_authorized',
      409,
      'Este convite perdeu a validade',
      'Peça um novo convite a quem administra a organização.',
    ],
    [
      'organization.membership_already_exists',
      409,
      'Este convite não pôde ser aceito agora',
      'foi registrada por outro pedido ao mesmo tempo',
    ],
  ]) {
    test(`explains the refusal ${code} and offers the way to the organizations`, async ({
      page,
    }) => {
      await signedInWith(page);
      const acceptances = await answerAcceptance(page, problem(status, code));
      await page.goto(LINK);

      await page.getByRole('button', { name: 'Aceitar convite' }).click();

      const alert = page.getByRole('alert');
      await expect(alert.getByRole('heading', { level: 2 })).toHaveText(title);
      await expect(alert).toContainText(guidance);
      await expect(alert).not.toContainText(code);
      // Tentar de novo não muda esta resposta: o botão dá lugar ao próximo passo, que recebe o foco
      // que era do botão em vez de deixá-lo no documento.
      await expect(page.getByRole('button', { name: 'Aceitar convite' })).toHaveCount(0);
      const wayOut = page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' });
      await expect(wayOut).toHaveAttribute('href', '/organizations');
      await expect(wayOut).toBeFocused();
      await expect(page).toHaveURL(LINK);
      expect(acceptances).toHaveLength(1);
    });
  }

  test('keeps the button for a person who still has to confirm the e-mail', async ({ page }) => {
    await signedInWith(page);
    await answerAcceptance(page, problem(403, 'invitation.recipient_unverified'));
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    const alert = page.getByRole('alert');
    await expect(alert).toContainText('Confirme seu e-mail para aceitar');
    await expect(alert).toContainText('saia pelo menu da conta e abra o link do convite de novo');
    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeEnabled();
  });

  test('explains an organization that is suspended', async ({ page }) => {
    await signedInWith(page);
    await answerAcceptance(page, problem(403, 'tenant.suspended'));
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    // O texto da suspensão, e não o de um papel que não permite a ação.
    await expect(page.getByRole('alert').getByRole('heading', { level: 2 })).toHaveText(
      'Organização suspensa',
    );
    await expect(page.getByRole('alert')).toContainText('não aceita operações no momento');
    await expect(page.getByRole('alert')).not.toContainText('tenant.suspended');
    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeEnabled();
  });

  test('stays busy while the browser leaves, so the used invitation is not sent again', async ({
    page,
  }) => {
    await signedInWith(page);
    const acceptances = await answerAcceptance(page, accepted());
    await simulateOverview(page, LUME);
    // O executor de testes espera uma navegação em curso terminar antes de olhar qualquer coisa,
    // então o intervalo entre a resposta do aceite e a saída não pode ser observado de fora. A
    // própria página faz o registro: cada mudança do documento anota como está o botão, e a última
    // anotação é como o documento foi deixado. O armazenamento da sessão é o caderno do teste, que
    // sobrevive à troca de documento; a interface não guarda nada ali.
    await page.addInitScript(() => {
      new MutationObserver(() => {
        const button = Array.from(document.querySelectorAll('button')).find((candidate) =>
          candidate.textContent.includes('Aceitar convite'),
        );
        if (button) {
          window.sessionStorage.setItem(
            'e2e-accept-button',
            JSON.stringify({ disabled: button.disabled, busy: button.getAttribute('aria-busy') }),
          );
        }
      }).observe(document, { subtree: true, childList: true, attributes: true });
    });
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    const whenLeft = await page.evaluate(() => window.sessionStorage.getItem('e2e-accept-button'));
    expect(JSON.parse(whenLeft ?? 'null')).toEqual({ disabled: true, busy: 'true' });
    expect(acceptances).toHaveLength(1);
  });

  test('leaves a session that ended to the session notice, and follows the choice to leave', async ({
    page,
  }) => {
    await signedInWith(page);
    const acceptances = await answerAcceptance(page, sessionExpired());
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    // Dito uma vez, pelo aviso; a página não o repete ao lado do botão.
    const notice = page.getByRole('dialog', { name: 'Sua sessão terminou' });
    await expect(notice).toBeVisible();
    await expect(page.locator('.nx-invitation__outcome')).toBeEmpty();
    await expect(page).toHaveURL(LINK);

    await notice.getByRole('button', { name: 'Ir para a página de entrada' }).click();

    await expect(page).toHaveURL('/?session=expired');
    expect(acceptances).toHaveLength(1);
  });

  test('replaces the message of a failed attempt by the outcome of the next', async ({ page }) => {
    await signedInWith(page);
    let answer = problem(503, 'platform.dependency_unavailable');
    const acceptances = await answerAcceptance(page, () => answer);
    await simulateOverview(page, LUME);
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(page.getByRole('alert')).toContainText('Serviço temporariamente indisponível');

    answer = accepted();
    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    expect(acceptances).toHaveLength(2);
  });

  test('offers the sign-in in another tab to a visitor, and keeps the invitation', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const addresses = addressesAskedFor(page);
    await answerSession(page, signedOut());
    const acceptances = await answerAcceptance(page, accepted());

    await page.goto(LINK);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Você recebeu um convite para o Nexus',
    );
    const signIn = page.getByRole('link', { name: 'Entrar em nova aba' });
    await expect(signIn).toHaveAttribute('href', '/oauth2/authorization/keycloak');
    await expect(signIn).toHaveAttribute('target', '_blank');
    // A aba em que se entra não recebe nenhuma referência à página que tem o token.
    await expect(signIn).toHaveAttribute('rel', 'noopener');
    // O visitante não é mandado embora, e nada é aceito em nome dele.
    await expect(page).toHaveURL(LINK);
    expect(acceptances).toHaveLength(0);
    expect(addresses.filter((address) => address.includes(TOKEN))).toEqual([]);
    // A recusa da sessão é a resposta esperada aqui.
    expect(console.problems.filter((problem) => !problem.includes('401'))).toEqual([]);
  });

  test('goes on by itself when the person comes back signed in', async ({ page }) => {
    let answer = signedOut();
    const session = { count: 0 };
    await page.route('**/app/api/v1/session', (route) => {
      session.count += 1;
      return route.fulfill(answer);
    });
    const listed = await answerOrganizations(page, [AURORA]);
    const acceptances = await answerAcceptance(page, accepted());
    await page.goto(LINK);
    await expect(page.getByRole('link', { name: 'Entrar em nova aba' })).toBeVisible();

    // A pessoa entrou na outra aba e voltou para esta.
    answer = signedIn();
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Aceitar convite');
    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeVisible();
    await expect(
      page.getByRole('button', { name: `Menu da conta de ${SESSION.displayName}` }),
    ).toBeVisible();
    // Voltar mostra o aceite; não aceita.
    expect(acceptances).toHaveLength(0);
    await expect(page).toHaveURL(LINK);

    // Um retorno posterior à aba deixa o aceite como está: nada é desenhado de novo e nada é
    // enviado. Desenhar de novo pediria outra vez as organizações do cabeçalho.
    const button = await page.getByRole('button', { name: 'Aceitar convite' }).elementHandle();
    const reads = session.count;
    expect(listed.count()).toBe(1);
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    // O observador da sessão lê a sessão em um retorno; espera essa leitura.
    await expect.poll(() => session.count).toBeGreaterThan(reads);
    // Uma requisição da página, feita depois daquela leitura e aguardada até o fim: quando ela
    // termina, o que a página for fazer com a resposta da leitura já começou. É uma ordem, não uma
    // pausa.
    await page.evaluate(() => fetch('/app/api/v1/session').then((response) => response.text()));
    expect(listed.count()).toBe(1);
    expect(await button.evaluate((node) => node.isConnected)).toBe(true);
    expect(acceptances).toHaveLength(0);
  });

  test('moves the focus to the acceptance when the person says they signed in', async ({
    page,
  }) => {
    let answer = signedOut();
    await page.route('**/app/api/v1/session', (route) => route.fulfill(answer));
    await answerOrganizations(page, [AURORA]);
    await page.goto(LINK);
    const said = page.getByRole('button', { name: 'Já entrei' });
    await expect(said).toBeVisible();

    answer = signedIn();
    await said.focus();
    await page.keyboard.press('Enter');

    // O botão saiu junto com o estado dele: o foco está no título do novo, e não perdido.
    await expect(page.getByRole('heading', { level: 1, name: 'Aceitar convite' })).toBeFocused();
  });

  test('says that the session could not be checked when the read fails', async ({ page }) => {
    let reachable = true;
    await page.route('**/app/api/v1/session', (route) =>
      reachable ? route.fulfill(signedOut()) : route.abort('connectionfailed'),
    );
    await page.goto(LINK);
    await expect(page.getByRole('button', { name: 'Já entrei' })).toBeVisible();

    reachable = false;
    await page.getByRole('button', { name: 'Já entrei' }).click();

    // Não é "sem sessão": a página não conseguiu perguntar, e a pessoa pode muito bem ter entrado.
    await expect(
      page.getByText(
        'Não foi possível verificar sua sessão agora. Confira a conexão e tente de novo.',
      ),
    ).toBeVisible();
    await expect(page.getByText('Ainda não encontramos sua sessão')).toHaveCount(0);
    await expect(page.getByRole('button', { name: 'Já entrei' })).toBeEnabled();
  });

  test('is drawn again for the account that signed in on another tab, keeping the invitation', async ({
    page,
  }) => {
    const other = {
      ...SESSION,
      identityId: '8e7d6c5b-4a39-4821-9f0e-1d2c3b4a5968',
      displayName: 'Carla Nunes',
    };
    let answer = signedIn();
    await page.route('**/app/api/v1/session', (route) => route.fulfill(answer));
    await answerOrganizations(page, [AURORA]);
    const acceptances = await answerAcceptance(page, accepted());
    await page.goto(LINK);
    await expect(page.getByText(`Você entrou como ${SESSION.displayName}`)).toBeVisible();

    // A pessoa saiu e entrou de novo, com a conta convidada, em outra aba.
    answer = signedIn(other);
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));

    await expect(page.getByText(`Você entrou como ${other.displayName}`)).toBeVisible();
    await expect(page.getByText(`Você entrou como ${SESSION.displayName}`)).toHaveCount(0);
    await expect(page).toHaveURL(LINK);
    expect(acceptances).toHaveLength(0);
  });

  test('says so when the person says they signed in and there is still no session', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto(LINK);

    await page.getByRole('button', { name: 'Já entrei' }).click();

    await expect(
      page.getByText('Ainda não encontramos sua sessão. Entre na outra aba e volte para cá.'),
    ).toBeVisible();
    await expect(page.getByRole('link', { name: 'Entrar em nova aba' })).toBeVisible();
  });

  for (const [description, address] of [
    ['no token', '/invitation'],
    ['a token cut short', `/invitation#token=${TOKEN.slice(0, 30)}`],
    ['the token in the query string', `/invitation?token=${TOKEN}`],
  ]) {
    test(`asks for the link again when the address carries ${description}`, async ({ page }) => {
      await signedInWith(page);
      const acceptances = await answerAcceptance(page, accepted());

      await page.goto(address);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Este link de convite está incompleto',
      );
      await expect(page.getByRole('button', { name: 'Aceitar convite' })).toHaveCount(0);
      expect(acceptances).toHaveLength(0);
    });
  }

  test('follows the address when another link is opened in the same tab', async ({ page }) => {
    await signedInWith(page);
    const acceptances = await answerAcceptance(page, accepted());
    await simulateOverview(page, LUME);
    // Um link cortado na hora de copiar, e depois colado inteiro por cima, na mesma aba.
    await page.goto(`/invitation#token=${TOKEN.slice(0, 30)}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Este link de convite está incompleto',
    );

    await pasteLinkInSameTab(page, TOKEN);
    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeVisible();

    // Outro convite aberto por cima deste: a página aceita o que o endereço mostra.
    await pasteLinkInSameTab(page, OTHER_TOKEN);
    await expect(page).toHaveURL(`/invitation#token=${OTHER_TOKEN}`);
    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    expect(acceptances.map((request) => request.postDataJSON())).toEqual([{ token: OTHER_TOKEN }]);
  });

  test('lets a person who signed in with the wrong account sign out from here', async ({
    page,
  }) => {
    await signedInWith(page);
    const signOuts = await answerSignOut(page, { status: 204 });
    await page.goto(LINK);

    await page.getByRole('button', { name: `Menu da conta de ${SESSION.displayName}` }).click();
    await page.locator('.nx-account-menu').getByRole('button', { name: 'Sair' }).click();

    await expect(page).toHaveURL(SESSION.identityProviderLogoutUrl);
    expect(signOuts).toHaveLength(1);
  });

  test('still offers the acceptance when the organizations of the header cannot be listed', async ({
    page,
  }) => {
    await answerSession(page, signedIn());
    await answerOrganizations(page, problem(503, 'platform.dependency_unavailable'));
    await page.goto(LINK);

    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeVisible();
    await expect(
      page.getByRole('button', { name: `Menu da conta de ${SESSION.displayName}` }),
    ).toBeVisible();
  });

  test('explains a failure of the session instead of guessing whether the person is signed in', async ({
    page,
  }) => {
    await answerSession(page, problem(503, 'platform.dependency_unavailable'));

    await page.goto(LINK);

    await expect(page.getByRole('alert')).toContainText('Serviço temporariamente indisponível');
    await expect(page.getByRole('button', { name: 'Tentar novamente' })).toBeVisible();
  });

  test('keeps nothing in the storage of the browser', async ({ page }) => {
    await signedInWith(page);
    await answerAcceptance(page, problem(409, 'invitation.not_pending'));
    await page.goto(LINK);
    await page.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(page.getByRole('alert')).toBeVisible();

    const kept = await page.evaluate(() => ({
      storage: window.localStorage.length + window.sessionStorage.length,
      cookies: document.cookie,
    }));
    expect(kept.storage).toBe(0);
    expect(kept.cookies).not.toContain(TOKEN);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await signedInWith(page);
    await answerAcceptance(page, problem(409, 'invitation.not_pending'));
    await page.goto(LINK);
    await expect(page.getByRole('button', { name: 'Aceitar convite' })).toBeVisible();
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(page.getByRole('alert')).toBeVisible();
    await expectAccessible(page);
  });

  test('has no accessibility problem for a visitor and for an incomplete link', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    await page.goto(LINK);
    await expect(page.getByRole('link', { name: 'Entrar em nova aba' })).toBeVisible();
    await expectAccessible(page);

    await page.goto('/invitation');
    await page.reload();
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Este link de convite está incompleto',
    );
    await expectAccessible(page);
  });
});

test.describe('invitation page without JavaScript', () => {
  test.use({ javaScriptEnabled: false });

  test('says that JavaScript is needed instead of staying blank', async ({ page }) => {
    await page.goto(LINK);

    await expect(page.getByRole('alert')).toContainText('O Nexus precisa de JavaScript');
  });
});
