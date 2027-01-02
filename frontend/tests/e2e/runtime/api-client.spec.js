/**
 * O cliente HTTP da interface contra a aplicação real: o que ele envia é aceito, e o que a
 * aplicação responde é aquilo para que ele foi escrito. Nada é simulado.
 *
 * Os outros projetos provam o que cada módulo faz com cada resposta, com as respostas escritas pelo
 * teste. Estes cenários provam a outra metade, a parte que uma resposta simulada pode errar: o
 * token de CSRF que a aplicação emite de verdade, a `ETag` que ela devolve e as recusas que ela dá
 * a uma versão velha ou ausente, os cursores de uma lista real, e uma sessão que terminou de
 * verdade.
 *
 * Como roda: a pessoa entra na aplicação; o navegador então abre uma página do servidor de
 * desenvolvimento, onde todo módulo pode ser importado pelo caminho, e os módulos chamam a API pelo
 * proxy desse servidor. Um cookie pertence a um host e não a uma porta, então a sessão que começou
 * na aplicação é a que o proxy encaminha. É também o arranjo em que se desenvolve (`npm run dev`),
 * e assim os cenários provam que ele funciona.
 *
 * Pré-condições: o ambiente está no ar, NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js) e a aplicação está nesta máquina, porque o servidor de desenvolvimento
 * está.
 *
 * Dados: os cenários precisam de uma organização de que a pessoa seja dona. Usam a que existe e só
 * a criam quando não há nenhuma, e assim execuções repetidas não acrescentam organizações; o que
 * cresce é a trilha de auditoria dela, pelas mudanças de nome feitas aqui, o que é da natureza
 * dela.
 */
import { expect, test } from '@playwright/test';
import { DEVELOPMENT_URL } from '../support/servers.js';
import { finishSignIn, signIn } from '../support/sign-in.js';

test.beforeEach(({ baseURL }) => {
  test.skip(
    new URL(baseURL ?? '').hostname !== new URL(DEVELOPMENT_URL).hostname,
    'The session cookie is only shared with the development server on the same host.',
  );
});

/**
 * Abre uma página da interface no servidor de desenvolvimento, com a sessão da aplicação.
 *
 * A lista de organizações é usada porque toda pessoa conectada pode abri-la, tenha o que tiver, e
 * porque ela faz o que toda página interna faz ao carregar: lê a sessão e começa a vigiá-la
 * (src/shared/components/app-page.js).
 *
 * @param {import('@playwright/test').Page} page uma página de um navegador conectado
 * @returns {Promise<void>} termina quando a página está carregada e quieta
 */
async function openClientPage(page) {
  await page.goto(`${DEVELOPMENT_URL}/organizations`);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
  await page.waitForLoadState('networkidle');
}

/**
 * A organização em que os cenários trabalham: uma de que a pessoa é dona, criada quando não há
 * nenhuma.
 *
 * @param {import('@playwright/test').Page} page uma página aberta por {@link openClientPage}
 * @returns {Promise<string>} o identificador da organização
 */
function ownedOrganization(page) {
  return page.evaluate(async () => {
    const { request } = await import('/src/shared/api/http-client.js');
    const { newIdempotencyKey } = await import('/src/shared/api/idempotency.js');
    const { items } = await request('/organizations');
    const owned = items.find(({ role, status }) => role === 'OWNER' && status === 'ACTIVE');
    if (owned) {
      return owned.id;
    }
    const created = await request('/organizations', {
      method: 'POST',
      body: {
        name: 'Verificação do cliente HTTP',
        slug: `verificacao-cliente-${Date.now().toString(36)}`,
      },
      idempotencyKey: newIdempotencyKey(),
    });
    return created.id;
  });
}

test.describe('the HTTP client against the real application', () => {
  test('a change carries the CSRF token and names the version it replaces', async ({ page }) => {
    await signIn(page);
    await openClientPage(page);
    const tenantId = await ownedOrganization(page);
    /** @type {Record<string, string>[]} */
    const changes = [];
    page.on('request', (request) => {
      if (request.method() === 'PATCH') {
        changes.push(request.headers());
      }
    });

    const outcome = await page.evaluate(async (id) => {
      const { createOrganizationScope } = await import('/src/shared/api/organization-scope.js');
      const { describeError } = await import('/src/shared/api/error-messages.js');
      const scope = createOrganizationScope(id);
      const refusal = async (action) => {
        try {
          await action();
          return null;
        } catch (error) {
          return { status: error.status, code: error.code, title: describeError(error).title };
        }
      };

      const read = await scope.requestVersioned('');
      const renamed = await scope.requestVersioned('', {
        method: 'PATCH',
        body: { name: `${read.value.name} (em revisão)` },
        ifMatch: read.etag,
      });
      // Alguém que ainda tem a primeira versão tenta mudar a organização.
      const stale = await refusal(() =>
        scope.requestVersioned('', {
          method: 'PATCH',
          body: { name: 'Nome de quem ficou para trás' },
          ifMatch: read.etag,
        }),
      );
      const unconditional = await refusal(() =>
        scope.request('', { method: 'PATCH', body: { name: 'Nome sem versão' } }),
      );
      const restored = await scope.requestVersioned('', {
        method: 'PATCH',
        body: { name: read.value.name },
        ifMatch: renamed.etag,
      });
      const after = await scope.requestVersioned('');
      return {
        original: read.value.name,
        tags: [read.etag, renamed.etag, restored.etag, after.etag],
        renamedTo: renamed.value.name,
        stale,
        unconditional,
        finalName: after.value.name,
        storage: window.localStorage.length + window.sessionStorage.length,
      };
    }, tenantId);

    expect(outcome.renamedTo).toBe(`${outcome.original} (em revisão)`);
    // Toda mudança aceita produziu uma versão nova, e uma leitura devolve a atual.
    expect(new Set(outcome.tags.slice(0, 3)).size).toBe(3);
    expect(outcome.tags[3]).toBe(outcome.tags[2]);
    expect(outcome.stale).toEqual({
      status: 412,
      code: 'organization.version_mismatch',
      title: 'Alguém alterou este item antes de você',
    });
    expect(outcome.unconditional).toMatchObject({
      status: 428,
      code: 'request.precondition_required',
    });
    // As mudanças recusadas não mudaram nada.
    expect(outcome.finalName).toBe(outcome.original);
    expect(outcome.storage).toBe(0);

    // O que saiu do navegador: o token de CSRF em toda mudança, a versão onde uma foi nomeada, e
    // nenhuma credencial escrita pelo script.
    expect(changes).toHaveLength(4);
    for (const headers of changes) {
      expect(headers['x-xsrf-token']).toMatch(/\S{16,}/);
      expect(headers.authorization).toBeUndefined();
    }
    expect(changes.map((headers) => headers['if-match'])).toEqual([
      outcome.tags[0],
      outcome.tags[0],
      undefined,
      outcome.tags[1],
    ]);
  });

  test('a real list is walked page by page, and a refused cursor restarts it', async ({ page }) => {
    await signIn(page);
    await openClientPage(page);
    const tenantId = await ownedOrganization(page);

    const outcome = await page.evaluate(async (id) => {
      const { withQuery } = await import('/src/shared/api/http-client.js');
      const { createCursorPager } = await import('/src/shared/api/cursor-pager.js');
      const { createOrganizationScope } = await import('/src/shared/api/organization-scope.js');
      const { describeError } = await import('/src/shared/api/error-messages.js');
      const scope = createOrganizationScope(id);

      // Mais dois eventos na trilha de auditoria, para a lista ter mais de uma página de um evento.
      const read = await scope.requestVersioned('');
      const renamed = await scope.requestVersioned('', {
        method: 'PATCH',
        body: { name: `${read.value.name} (paginação)` },
        ifMatch: read.etag,
      });
      await scope.requestVersioned('', {
        method: 'PATCH',
        body: { name: read.value.name },
        ifMatch: renamed.etag,
      });

      const summary = ({ items, pageNumber, hasPrevious, hasNext, restarted }) => ({
        ids: items.map((event) => event.id),
        pageNumber,
        hasPrevious,
        hasNext,
        restarted,
      });
      const pager = createCursorPager({
        limit: 1,
        loadPage: ({ cursor, limit, signal }) =>
          scope.request(withQuery('/audit', { cursor, limit }), { signal }),
      });
      const first = summary(await pager.first());
      const second = summary(await pager.next());
      const back = summary(await pager.previous());

      // Uma lista cujo cursor o servidor não aceita mais quando a pessoa pede a próxima página.
      const broken = createCursorPager({
        limit: 1,
        loadPage: ({ cursor, limit, signal }) =>
          scope.request(withQuery('/audit', { cursor: cursor && 'not-a-cursor', limit }), {
            signal,
          }),
      });
      await broken.first();
      const restarted = summary(await broken.next());

      let refusedCursor = null;
      try {
        await scope.request(withQuery('/audit', { cursor: 'not-a-cursor', limit: 1 }));
      } catch (error) {
        refusedCursor = { status: error.status, code: error.code };
      }
      let otherOrganization = null;
      try {
        await createOrganizationScope(crypto.randomUUID()).request('');
      } catch (error) {
        otherOrganization = {
          status: error.status,
          code: error.code,
          title: describeError(error).title,
        };
      }
      return { first, second, back, restarted, refusedCursor, otherOrganization };
    }, tenantId);

    expect(outcome.first).toMatchObject({ pageNumber: 1, hasPrevious: false, hasNext: true });
    expect(outcome.first.ids).toHaveLength(1);
    expect(outcome.second).toMatchObject({ pageNumber: 2, hasPrevious: true });
    expect(outcome.second.ids).toHaveLength(1);
    expect(outcome.second.ids).not.toEqual(outcome.first.ids);
    expect(outcome.back).toEqual(outcome.first);

    expect(outcome.refusedCursor).toMatchObject({ status: 400 });
    expect(outcome.refusedCursor?.code).toMatch(/\.invalid_(?:[a-z]+_)*cursor$/);
    expect(outcome.restarted).toMatchObject({ pageNumber: 1, restarted: true });
    expect(outcome.restarted.ids).toEqual(outcome.first.ids);

    // Uma organização a que a pessoa não pertence é exatamente igual a uma que não existe.
    expect(outcome.otherOrganization).toEqual({
      status: 404,
      code: 'tenant.not_found',
      title: 'Não encontramos este item',
    });
  });

  test('a session that ended is announced once and recovered without leaving the page', async ({
    page,
    context,
  }) => {
    await signIn(page);
    await openClientPage(page);
    // A página já vigia a sessão dela, como toda página interna; nada é iniciado aqui.
    await page.evaluate(() => {
      // O que a página guarda em memória, para ser encontrado intacto depois: uma recarga o
      // perderia.
      window.workInProgress = 'Rascunho que não pode se perder';
    });

    // A sessão termina nos termos do servidor com a página aberta; aqui, perdendo o cookie dela.
    await context.clearCookies({ name: 'NEXUS_SESSION' });
    const refused = await page.evaluate(async () => {
      const { request } = await import('/src/shared/api/http-client.js');
      const results = await Promise.allSettled([request('/organizations'), request('/session')]);
      return results.map(({ reason }) => ({ status: reason?.status, code: reason?.code }));
    });
    expect(refused).toEqual([
      { status: 401, code: 'auth.authentication_required' },
      { status: 401, code: 'auth.authentication_required' },
    ]);

    // Duas requisições falharam; a pessoa é avisada uma vez.
    const dialog = page.getByRole('dialog', { name: 'Sua sessão terminou' });
    await expect(dialog).toHaveCount(1);
    await expect(dialog).toBeVisible();

    // O caminho de volta que o diálogo oferece: um login em outra aba.
    const [tab] = await Promise.all([
      context.waitForEvent('page'),
      dialog.getByRole('link', { name: 'Entrar em nova aba' }).click(),
    ]);
    await finishSignIn(tab);
    // A aba que entrou não recebeu nenhuma referência à página que a abriu.
    expect(await tab.evaluate(() => window.opener)).toBeNull();
    await tab.close();

    // De volta à primeira aba.
    await page.bringToFront();
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expect(dialog).toHaveCount(0);
    await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');
    expect(await page.evaluate(() => window.workInProgress)).toBe(
      'Rascunho que não pode se perder',
    );

    // A mesma página funciona de novo, com a sessão nova.
    const organizations = await page.evaluate(async () => {
      const { request } = await import('/src/shared/api/http-client.js');
      return (await request('/organizations')).items.length;
    });
    expect(organizations).toBeGreaterThan(0);
  });
});
