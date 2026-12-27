/**
 * The HTTP client of the interface against the real application: what it sends is accepted, and
 * what the application answers is what the client was written for. Nothing is simulated.
 *
 * The other projects prove what each module does with each answer, with the answers written by
 * the test. These scenarios prove the other half, the part a simulated answer can get wrong: the
 * CSRF token the application really issues, the `ETag` it really returns and the refusals it
 * really gives to a stale or missing version, the cursors of a real list, and a session that
 * really ended.
 *
 * How it runs: the person signs in on the application; the browser then opens a page of the
 * development server, where every module can be imported by its path, and the modules call the
 * API through that server's proxy. A cookie belongs to a host and not to a port, so the session
 * that began on the application is the one the proxy forwards. This is also the arrangement a
 * developer works in (`npm run dev`), so the scenarios prove it works.
 *
 * Preconditions: the environment is up, NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js) and the application is on this machine, because the development server is.
 *
 * Data: the scenarios need one organization owned by the person. They use the one that exists and
 * create it only when there is none, so repeated runs do not add organizations; what does grow is
 * the audit trail of that organization, by the renames made here, which is its nature.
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
 * Opens a page of the interface on the development server, with the session of the application.
 *
 * The list of organizations is used because every signed-in person can open it, whatever they
 * have, and because it does what every internal page does on load: it reads the session and
 * starts watching it (src/shared/components/app-page.js).
 *
 * @param {import('@playwright/test').Page} page a page of a browser that is signed in
 * @returns {Promise<void>} resolves once the page is loaded and quiet
 */
async function openClientPage(page) {
  await page.goto(`${DEVELOPMENT_URL}/organizations`);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Suas organizações');
  await page.waitForLoadState('networkidle');
}

/**
 * The organization the scenarios work on: one the person owns, created when there is none.
 *
 * @param {import('@playwright/test').Page} page a page opened by {@link openClientPage}
 * @returns {Promise<string>} the identifier of the organization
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
      // Somebody who still holds the first version tries to change the organization.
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
    // Every accepted change produced a new version, and a read returns the current one.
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
    // The refused changes changed nothing.
    expect(outcome.finalName).toBe(outcome.original);
    expect(outcome.storage).toBe(0);

    // What left the browser: the CSRF token on every change, the version where one was named,
    // and no credential written by the script.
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

      // Two more events in the audit trail, so the list has more than one page of one event.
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

      // A list whose cursor the server no longer accepts when the person asks for the next page.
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

    // An organization the person does not belong to looks exactly like one that does not exist.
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
    // The page already watches its session, as every internal page does; nothing is started here.
    await page.evaluate(() => {
      // What the page holds in memory, to be found untouched afterwards: a reload would lose it.
      window.workInProgress = 'Rascunho que não pode se perder';
    });

    // The session ends on the server's terms while the page is open; here, by losing its cookie.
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

    // Two requests failed; the person is told once.
    const dialog = page.getByRole('dialog', { name: 'Sua sessão terminou' });
    await expect(dialog).toHaveCount(1);
    await expect(dialog).toBeVisible();

    // The way back offered by the dialog: a sign-in in another tab.
    const [tab] = await Promise.all([
      context.waitForEvent('page'),
      dialog.getByRole('link', { name: 'Entrar em nova aba' }).click(),
    ]);
    await finishSignIn(tab);
    // The tab that signed in got no handle on the page that opened it.
    expect(await tab.evaluate(() => window.opener)).toBeNull();
    await tab.close();

    // Back on the first tab.
    await page.bringToFront();
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expect(dialog).toHaveCount(0);
    await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');
    expect(await page.evaluate(() => window.workInProgress)).toBe(
      'Rascunho que não pode se perder',
    );

    // The same page works again, with the new session.
    const organizations = await page.evaluate(async () => {
      const { request } = await import('/src/shared/api/http-client.js');
      return (await request('/organizations')).items.length;
    });
    expect(organizations).toBeGreaterThan(0);
  });
});
