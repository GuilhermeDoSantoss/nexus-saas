/**
 * Criação de uma organização (`/new-organization`): o que é enviado, como cada recusa aparece, e o
 * que protege a pessoa de criar duas. As respostas do backend são simuladas
 * (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  SESSION,
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { emptySummaryOf, simulateOverview } from '../support/overview.js';

/** A organização que os cenários criam, e a resposta do backend para ela. */
const CREATED = {
  id: '5c1e7a90-2b3d-4f6a-8e9b-0a1c2d3e4f5a',
  name: 'Oficina Boreal',
  slug: 'oficina-boreal',
};

/**
 * Responde a criação e registra cada requisição que chegou a ela.
 *
 * @param {import('@playwright/test').Page} page
 * @param {(request: import('@playwright/test').Request, index: number) => object | 'abort'} answer
 *   o que `route.fulfill` recebe em cada requisição, ou 'abort' para derrubar a conexão
 * @returns {Promise<import('@playwright/test').Request[]>} as requisições, conforme chegam
 */
async function answerCreation(page, answer) {
  const requests = [];
  await page.route('**/app/api/v1/organizations', (route) => {
    if (route.request().method() !== 'POST') {
      return route.fallback();
    }
    requests.push(route.request());
    const chosen = answer(route.request(), requests.length - 1);
    return chosen === 'abort' ? route.abort('connectionreset') : route.fulfill(chosen);
  });
  return requests;
}

const created = () => ({ status: 201, json: CREATED });

/**
 * O backend depois que a organização existe: a página que abre após a criação a encontra na lista
 * da pessoa, que é proprietária dela, ainda sem nada dentro. O formulário continua lendo a lista
 * que o teste deu, de antes da criação.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<void>}
 */
async function answerCreated(page) {
  const owned = { ...CREATED, status: 'ACTIVE', role: 'OWNER' };
  await page.route('**/app/api/v1/organizations', (route) => {
    const from = new URL(route.request().frame().url()).pathname;
    return route.request().method() === 'GET' && from === '/overview'
      ? route.fulfill({ json: { items: [owned] } })
      : route.fallback();
  });
  await simulateOverview(page, owned, { summary: emptySummaryOf('OWNER') });
}

/**
 * A mensagem do erro de um campo, lida onde o formulário a escreve.
 *
 * A descrição acessível de um campo junta o texto de ajuda e o erro; uma verificação sobre a
 * descrição passa só com a ajuda quando os dois têm palavras em comum.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} field o `name` do campo
 * @returns {import('@playwright/test').Locator}
 */
const fieldError = (page, field) => page.locator(`.invalid-feedback[id$="-${field}-error"]`);

test.describe('new organization page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('creates the organization and opens it', async ({ page }) => {
    const console = watchConsole(page);
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, created);
    await answerCreated(page);
    await page.goto('/new-organization');

    await page.getByLabel('Nome da organização').fill('  Oficina Boreal ');
    await expect(page.getByLabel('Identificador')).toHaveValue('oficina-boreal');
    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
    await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toBeVisible();
    expect(creations).toHaveLength(1);
    expect(creations[0].postDataJSON()).toEqual({ name: 'Oficina Boreal', slug: 'oficina-boreal' });
    expect(creations[0].headers()['x-xsrf-token']).toBe(CSRF_TOKEN);
    expect(creations[0].headers()['idempotency-key']).toMatch(/^[A-Za-z0-9_-]{16,128}$/);
    console.expectClean();
  });

  test('welcomes a first access and offers no way back to a list that is empty', async ({
    page,
  }) => {
    await signedInWith(page, { session: { ...SESSION, firstAccess: true }, organizations: [] });

    await page.goto('/new-organization');

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Crie sua organização');
    await expect(page.getByText('Seu acesso foi criado. Boas-vindas ao Nexus')).toBeVisible();
    await expect(page.getByRole('link', { name: 'Cancelar' })).toHaveCount(0);
    await expect(
      page.getByText('Ela começa no plano FREE, com até 5 projetos ativos.'),
    ).toBeVisible();
    await expect(page.getByText('Recebeu um convite?')).toBeVisible();
  });

  test('offers the way back to a person who already has organizations', async ({ page }) => {
    await signedInWith(page);

    await page.goto('/new-organization');

    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Nova organização');
    await expect(page.getByText('Seu acesso foi criado')).toHaveCount(0);
    await expect(page.getByRole('link', { name: 'Cancelar' })).toHaveAttribute(
      'href',
      '/organizations',
    );
  });

  test('suggests the identifier from the name until the person writes one', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    await page.goto('/new-organization');
    const name = page.getByLabel('Nome da organização');
    const slug = page.getByLabel('Identificador');

    await name.fill('Ação & Reação Ltda.');
    await expect(slug).toHaveValue('acao-reacao-ltda');

    await slug.fill('acao');
    await name.fill('Ação & Reação Consultoria');
    await expect(slug).toHaveValue('acao');

    // Apagado à mão, ele volta a acompanhar o nome.
    await slug.fill('');
    await name.fill('Reação');
    await expect(slug).toHaveValue('reacao');
  });

  test('counts the length of the name as the backend does', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, () =>
      problem(503, 'platform.dependency_unavailable'),
    );
    await page.goto('/new-organization');
    const name = page.getByLabel('Nome da organização');
    await page.getByLabel('Identificador').fill('oficina-boreal');

    // 151 letras: uma a mais do que o backend aceita.
    await name.fill('a'.repeat(151));
    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect(fieldError(page, 'name')).toHaveText('Use até 150 caracteres no nome.');
    expect(creations).toHaveLength(0);

    // 150 quando a sequência de espaços conta como um, que é como o backend o guarda: enviado.
    await name.fill(`${'a'.repeat(75)}    ${'b'.repeat(74)}`);
    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect.poll(() => creations.length).toBe(1);
    await expect(fieldError(page, 'name')).toHaveCount(0);
  });

  test('checks the fields before sending and sends nothing while they are wrong', async ({
    page,
  }) => {
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, created);
    await page.goto('/new-organization');
    const name = page.getByLabel('Nome da organização');
    const slug = page.getByLabel('Identificador');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(name).toHaveAttribute('aria-invalid', 'true');
    await expect(name).toHaveAccessibleDescription(/Informe o nome da organização\./);
    await expect(name).toBeFocused();
    await expect(slug).toHaveAttribute('aria-invalid', 'true');

    await name.fill('Oficina Boreal');
    await slug.fill('Oficina_Boreal');
    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(name).not.toHaveAttribute('aria-invalid');
    await expect(slug).toHaveAttribute('aria-invalid', 'true');
    await expect(fieldError(page, 'slug')).toHaveText(/^Use de 3 a 63 caracteres/);
    expect(creations).toHaveLength(0);
  });

  test('keeps the form and points at the identifier when it is already taken', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, (_, index) =>
      index === 0 ? problem(409, 'organization.slug_unavailable') : created(),
    );
    await answerCreated(page);
    await page.goto('/new-organization');
    const name = page.getByLabel('Nome da organização');
    const slug = page.getByLabel('Identificador');
    await name.fill('Oficina Boreal');
    await slug.fill('oficina');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(slug).toHaveAttribute('aria-invalid', 'true');
    await expect(slug).toHaveAccessibleDescription(
      /Este identificador já está em uso\. Escolha outro\./,
    );
    await expect(slug).toBeFocused();
    await expect(name).toHaveValue('Oficina Boreal');
    await expect(slug).toHaveValue('oficina');
    await expect(page).toHaveURL('/new-organization');
    await expect(page.getByRole('button', { name: 'Criar organização' })).toBeEnabled();

    // Outro identificador é outro pedido: leva uma chave própria.
    await slug.fill('oficina-boreal');
    await expect(slug).not.toHaveAttribute('aria-invalid');
    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
    expect(creations).toHaveLength(2);
    expect(creations[1].headers()['idempotency-key']).not.toBe(
      creations[0].headers()['idempotency-key'],
    );
  });

  test('sends one request for a double activation', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    let release;
    const held = new Promise((resolve) => {
      release = resolve;
    });
    const creations = [];
    await page.route('**/app/api/v1/organizations', async (route) => {
      if (route.request().method() !== 'POST') {
        return route.fallback();
      }
      creations.push(route.request());
      await held;
      return route.fulfill(created());
    });
    await answerCreated(page);
    await page.goto('/new-organization');
    await page.getByLabel('Nome da organização').fill('Oficina Boreal');
    const button = page.getByRole('button', { name: 'Criar organização' });

    await button.click();
    await expect(button).toBeDisabled();
    await expect(button).toHaveAttribute('aria-busy', 'true');
    await button.dispatchEvent('click');
    await page.getByLabel('Identificador').press('Enter');
    release();

    await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
    expect(creations).toHaveLength(1);
  });

  test('repeats with the same key after an answer that never arrived, so nothing is created twice', async ({
    page,
  }) => {
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, (_, index) => (index === 0 ? 'abort' : created()));
    await answerCreated(page);
    await page.goto('/new-organization');
    await page.getByLabel('Nome da organização').fill('Oficina Boreal');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    const alert = page.getByRole('alert');
    await expect(alert).toContainText('Não foi possível confirmar o resultado da operação');
    await expect(alert).toContainText('Envie de novo, sem alterar os dados');
    await expect(page.getByLabel('Nome da organização')).toHaveValue('Oficina Boreal');
    await expect(page.getByLabel('Identificador')).toHaveValue('oficina-boreal');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
    expect(creations).toHaveLength(2);
    expect(creations[1].headers()['idempotency-key']).toBe(
      creations[0].headers()['idempotency-key'],
    );
    expect(creations[1].postDataJSON()).toEqual(creations[0].postDataJSON());
  });

  test.describe('when the answer never arrived', () => {
    const submit = (page) => page.getByRole('button', { name: 'Criar organização' }).click();
    const alert = (page) => page.getByRole('alert');

    /**
     * Preenche e envia a criação a um servidor que perde a primeira resposta.
     *
     * @param {import('@playwright/test').Page} page
     * @param {{ applied: boolean, readable?: boolean, owned?: object[] }} options se a organização
     *   foi gravada, se a lista da pessoa pode ser lida depois do envio, e as que ela já tinha
     * @returns {Promise<{ creations: import('@playwright/test').Request[], list: { readable:
     *   boolean } }>} as criações enviadas, e a lista, que o teste pode voltar a deixar ler
     */
    async function loseCreation(page, { applied, readable = true, owned = [] }) {
      await signedInWith(page, { organizations: owned });
      const list = { readable, items: [] };
      await page.route('**/app/api/v1/organizations', (route) => {
        if (route.request().method() !== 'GET' || creations.length === 0) {
          return route.fallback();
        }
        return route.fulfill(
          list.readable
            ? { json: { items: list.items } }
            : problem(503, 'platform.dependency_unavailable'),
        );
      });
      const creations = await answerCreation(page, (_, index) => {
        if (index > 0) {
          return created();
        }
        list.items = applied ? [...owned, { ...CREATED, status: 'ACTIVE', role: 'OWNER' }] : owned;
        return 'abort';
      });
      await answerCreated(page);
      await page.goto('/new-organization');
      await page.getByLabel('Nome da organização').fill('Oficina Boreal');
      await submit(page);
      return { creations, list };
    }

    test('opens the organization when the list already has it, without asking again', async ({
      page,
    }) => {
      const { creations } = await loseCreation(page, { applied: true });

      await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
      expect(creations).toHaveLength(1);
    });

    test('does not take for the new one an organization the person already had', async ({
      page,
    }) => {
      const owned = [{ ...CREATED, name: 'Oficina antiga', status: 'ACTIVE', role: 'OWNER' }];
      const { creations } = await loseCreation(page, { applied: false, owned });

      await expect(alert(page)).toContainText('Envie de novo, sem alterar os dados');
      await expect(page).toHaveURL('/new-organization');
      expect(creations).toHaveLength(1);
    });

    test('sends no other data before saying that the first organization exists', async ({
      page,
    }) => {
      const { creations, list } = await loseCreation(page, { applied: true, readable: false });
      await expect(alert(page)).toContainText('Envie de novo, sem alterar os dados');

      await page.getByLabel('Nome da organização').fill('Oficina Austral');
      list.readable = true;
      await submit(page);

      await expect(alert(page)).toContainText('A organização do seu pedido anterior foi criada');
      await expect(alert(page)).toContainText('“Oficina Boreal” já é sua');
      await expect(page.getByLabel('Nome da organização')).toHaveValue('Oficina Austral');
      await expectAccessible(page);
      expect(creations).toHaveLength(1);

      await page.getByRole('button', { name: 'Abrir organização' }).click();
      await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
      expect(creations).toHaveLength(1);
    });

    test('sends no other data while the list cannot tell', async ({ page }) => {
      const { creations } = await loseCreation(page, { applied: true, readable: false });
      await expect(alert(page)).toContainText('Envie de novo, sem alterar os dados');

      await page.getByLabel('Nome da organização').fill('Oficina Austral');
      await submit(page);

      await expect(alert(page)).toContainText('Os dados de agora não foram enviados');
      await expect(page.getByLabel('Nome da organização')).toHaveValue('Oficina Austral');
      expect(creations).toHaveLength(1);
    });

    test('sends the new data, as another request, when the first was not carried out', async ({
      page,
    }) => {
      const { creations } = await loseCreation(page, { applied: false });
      await expect(alert(page)).toContainText('Envie de novo, sem alterar os dados');

      await page.getByLabel('Nome da organização').fill('Oficina Austral');
      await submit(page);

      await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
      expect(creations.map((request) => request.postDataJSON().name)).toEqual([
        'Oficina Boreal',
        'Oficina Austral',
      ]);
      expect(creations[1].headers()['idempotency-key']).not.toBe(
        creations[0].headers()['idempotency-key'],
      );
    });
  });

  test('says how long to wait when the creation limit was reached', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    await answerCreation(page, () => ({
      ...problem(429, 'request.rate_limited'),
      headers: { 'Retry-After': '120', 'X-Correlation-Id': 'c-1' },
    }));
    await page.goto('/new-organization');
    await page.getByLabel('Nome da organização').fill('Oficina Boreal');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(page.getByRole('alert')).toContainText('2 minutos');
    await expect(page.getByLabel('Nome da organização')).toHaveValue('Oficina Boreal');
    await expect(page).toHaveURL('/new-organization');
  });

  test('places the refusals of the backend on the field they are about', async ({ page }) => {
    await signedInWith(page, { organizations: [] });
    let code = 'organization.invalid_name';
    await answerCreation(page, () => problem(400, code));
    await page.goto('/new-organization');
    const name = page.getByLabel('Nome da organização');
    const slug = page.getByLabel('Identificador');
    await name.fill('Oficina Boreal');

    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect(name).toHaveAttribute('aria-invalid', 'true');
    // A recusa cobre um nome longo demais e um com caracteres que ninguém vê.
    await expect(fieldError(page, 'name')).toHaveText(
      'O nome precisa ter até 150 caracteres e não pode ter caracteres de controle. Se ele foi colado, digite-o de novo.',
    );
    await expect(name).toHaveAccessibleDescription(/não pode ter caracteres de controle/);

    code = 'organization.invalid_slug';
    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect(slug).toHaveAttribute('aria-invalid', 'true');
    // A ajuda do campo começa com a mesma regra, então a descrição sozinha não prova nada: a
    // mensagem do erro é lida onde é escrita.
    await expect(fieldError(page, 'slug')).toHaveText(/^Use de 3 a 63 caracteres/);
  });

  test('keeps what was typed when the session ends while the form is being filled in', async ({
    page,
  }) => {
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, () => sessionExpired());
    await page.goto('/new-organization');
    await page.getByLabel('Nome da organização').fill('Oficina Boreal');

    await page.getByRole('button', { name: 'Criar organização' }).click();

    await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toBeVisible();
    await expect(page.getByLabel('Nome da organização')).toHaveValue('Oficina Boreal');
    await expect(page.getByLabel('Identificador')).toHaveValue('oficina-boreal');
    await expect(page).toHaveURL('/new-organization');
    expect(creations).toHaveLength(1);
  });

  test('is operable with the keyboard alone', async ({ page, isMobile }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await signedInWith(page, { organizations: [] });
    const creations = await answerCreation(page, created);
    await answerCreated(page);
    await page.goto('/new-organization');
    await expect(page.getByLabel('Nome da organização')).toBeVisible();

    // Nada toma o foco ao carregar: um leitor de tela começa no topo da página.
    expect(await page.evaluate(() => document.activeElement?.tagName)).toBe('BODY');
    await page.getByLabel('Nome da organização').focus();
    await page.keyboard.type('Oficina Boreal');
    await page.keyboard.press('Tab');
    await expect(page.getByLabel('Identificador')).toBeFocused();
    await page.keyboard.press('Tab');
    await expect(page.getByRole('button', { name: 'Criar organização' })).toBeFocused();
    await page.keyboard.press('Enter');

    await expect(page).toHaveURL(`/overview?organization=${CREATED.id}`);
    expect(creations).toHaveLength(1);
  });

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto('/new-organization');

    await expect(page).toHaveURL('/');
  });

  test('explains a failure of the session instead of showing a form that cannot work', async ({
    page,
  }) => {
    await answerSession(page, problem(503, 'platform.dependency_unavailable'));

    await page.goto('/new-organization');

    await expect(page.getByRole('alert')).toContainText('Serviço temporariamente indisponível');
    await expect(page.getByLabel('Nome da organização')).toHaveCount(0);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await signedInWith(page, { organizations: [AURORA] });
    await page.goto('/new-organization');
    await expect(page.getByLabel('Nome da organização')).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem with the errors on screen', async ({ page }) => {
    await answerSession(page, signedIn());
    await page.route('**/app/api/v1/organizations', (route) =>
      route.request().method() === 'GET'
        ? route.fulfill({ json: { items: [] } })
        : route.abort('connectionreset'),
    );
    await page.goto('/new-organization');
    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect(page.getByLabel('Nome da organização')).toHaveAttribute('aria-invalid', 'true');
    await expectAccessible(page);

    await page.getByLabel('Nome da organização').fill('Oficina Boreal');
    await page.getByRole('button', { name: 'Criar organização' }).click();
    await expect(page.getByRole('alert')).toContainText(
      'Não foi possível confirmar o resultado da operação',
    );
    await expectAccessible(page);
  });
});
