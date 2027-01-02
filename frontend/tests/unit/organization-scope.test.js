/**
 * O escopo de uma organização: as requisições dele vão só para aquela organização e, depois que a
 * pessoa saiu dela, nenhuma resposta é entregue, e assim dados de uma nunca são desenhados em
 * outra.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { isCancellation } from '../../src/shared/utils/cancellation.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BOREAL = '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed';

const json = (body, headers = {}) =>
  new Response(JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...headers },
  });

/**
 * Um fetch cuja resposta é liberada pelo teste.
 *
 * @param {object} [options]
 * @param {boolean} [options.honoursAbort] true, o padrão, encerra a requisição quando o sinal dela
 *   aborta, como faz um navegador; false a mantém em andamento, o que representa uma resposta que
 *   já estava a caminho e que só o escopo pode impedir de ser entregue
 */
function controllableFetch({ honoursAbort = true } = {}) {
  const calls = [];
  const fetchMock = vi.fn(
    (path, { signal }) =>
      new Promise((resolve, reject) => {
        calls.push({ path, signal, answer: (body) => resolve(json(body)) });
        if (honoursAbort) {
          signal.addEventListener('abort', () => reject(signal.reason), { once: true });
        }
      }),
  );
  return { fetchMock, calls };
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
});

describe('createOrganizationScope', () => {
  it('addresses every request to its organization', async () => {
    fetch.mockImplementation(async () => json({ items: [] }));
    const scope = createOrganizationScope(AURORA);

    await scope.request('/projects?limit=25');

    expect(fetch.mock.calls[0][0]).toBe(`/app/api/v1/organizations/${AURORA}/projects?limit=25`);
    expect(scope.tenantId).toBe(AURORA);
  });

  it('passes the options of the request on, and answers the version of a versioned resource', async () => {
    fetch.mockImplementation(async () => json({ name: 'Aurora Sul' }, { ETag: '"4.owner"' }));
    const scope = createOrganizationScope(AURORA);

    const changed = await scope.requestVersioned('', {
      method: 'PATCH',
      body: { name: 'Aurora Sul' },
      ifMatch: '"3.owner"',
    });

    expect(changed).toEqual({ value: { name: 'Aurora Sul' }, etag: '"4.owner"' });
    const [path, options] = fetch.mock.calls[0];
    expect(path).toBe(`/app/api/v1/organizations/${AURORA}`);
    expect(options.method).toBe('PATCH');
    expect(options.headers['If-Match']).toBe('"3.owner"');
  });

  it.each([
    ['a slug', 'aurora-engenharia'],
    ['an identifier of another UUID version', '7f3c1d52-9a4e-1b6f-8d21-0c5e9a7b3f10'],
    ['an identifier followed by a path', `${AURORA}/../${BOREAL}`],
    ['an identifier with a query', `${AURORA}?x=1`],
    ['an identifier without hyphens', AURORA.replaceAll('-', '')],
    ['an empty text', ''],
    ['nothing', undefined],
  ])('refuses %s as the organization', (_case, tenantId) => {
    expect(() => createOrganizationScope(tenantId)).toThrow(TypeError);
  });

  it('accepts the identifier in upper case, as the backend does', () => {
    expect(createOrganizationScope(AURORA.toUpperCase()).tenantId).toBe(AURORA.toUpperCase());
  });

  // Os cinco últimos começam com uma barra e ainda seriam enviados ao caminho de outra organização:
  // o navegador resolve segmentos de ponto, as formas codificadas deles e barras invertidas antes
  // de enviar.
  it.each([
    'projects',
    'https://attacker.example/x',
    '?limit=1',
    `/../${BOREAL}/projects`,
    `/projects/../../${BOREAL}/projects`,
    `/%2e%2e/${BOREAL}/projects`,
    `/..\\${BOREAL}/projects`,
    `/.%2E/${BOREAL}`,
  ])('refuses the resource %j, which is not a path under the organization', async (resource) => {
    const scope = createOrganizationScope(AURORA);

    await expect(scope.request(resource)).rejects.toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('accepts a path whose dot segments stay under the organization', async () => {
    fetch.mockImplementation(async () => json({ items: [] }));
    const scope = createOrganizationScope(AURORA);

    await expect(scope.request('/projects/./x/../y')).resolves.toEqual({ items: [] });
  });
});

describe('leaving an organization', () => {
  it('cancels the requests in flight', async () => {
    const { fetchMock, calls } = controllableFetch();
    vi.stubGlobal('fetch', fetchMock);
    const scope = createOrganizationScope(AURORA);

    const projects = scope.request('/projects');
    const members = scope.request('/members');
    scope.close();

    await expect(projects).rejects.toSatisfy(isCancellation);
    await expect(members).rejects.toSatisfy(isCancellation);
    expect(calls.every((call) => call.signal.aborted)).toBe(true);
    expect(scope.signal.aborted).toBe(true);
  });

  it('never delivers the late answer of the organization that was left', async () => {
    // Aqui o cancelamento não para o transporte: a resposta da Aurora chega mesmo, depois de a
    // pessoa ter saído, e é o escopo que precisa retê-la.
    const { fetchMock, calls } = controllableFetch({ honoursAbort: false });
    vi.stubGlobal('fetch', fetchMock);
    const aurora = createOrganizationScope(AURORA);
    const boreal = createOrganizationScope(BOREAL);
    const drawn = [];
    let lateFailure;

    const late = aurora.request('/projects').then(
      (page) => drawn.push(page),
      (error) => {
        lateFailure = error;
      },
    );
    // A pessoa troca para outra organização enquanto a primeira resposta está a caminho.
    aurora.close();
    const current = boreal.request('/projects').then((page) => drawn.push(page));
    calls[0].answer({ items: ['a project of Aurora'] });
    calls[1].answer({ items: ['a project of Boreal'] });
    await Promise.all([late, current]);

    expect(drawn).toEqual([{ items: ['a project of Boreal'] }]);
    expect(lateFailure).toSatisfy(isCancellation);
  });

  it('withholds an answer that had fully arrived when the organization was left', async () => {
    // O corpo já foi lido; cancelar a requisição não pode desfazer isso, o escopo precisa.
    const scope = createOrganizationScope(AURORA);
    fetch.mockImplementation(async () => {
      const response = json({ items: ['a project of Aurora'] });
      vi.spyOn(response, 'json').mockImplementation(async () => {
        scope.close();
        return { items: ['a project of Aurora'] };
      });
      return response;
    });

    await expect(scope.request('/projects')).rejects.toSatisfy(isCancellation);
  });

  it('refuses every request afterwards, without sending it', async () => {
    const scope = createOrganizationScope(AURORA);
    scope.close();

    await expect(scope.request('/projects')).rejects.toSatisfy(isCancellation);
    await expect(scope.requestVersioned('')).rejects.toSatisfy(isCancellation);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('does not disturb the scope of another organization', async () => {
    fetch.mockImplementation(async () => json({ items: [] }));
    const aurora = createOrganizationScope(AURORA);
    const boreal = createOrganizationScope(BOREAL);

    aurora.close();

    await expect(boreal.request('/projects')).resolves.toEqual({ items: [] });
  });

  it('still lets the caller cancel one request of an open scope', async () => {
    const { fetchMock } = controllableFetch();
    vi.stubGlobal('fetch', fetchMock);
    const scope = createOrganizationScope(AURORA);
    const search = new AbortController();

    const superseded = scope.request('/projects?search=a', { signal: search.signal });
    search.abort();

    await expect(superseded).rejects.toSatisfy(isCancellation);
    expect(scope.signal.aborted).toBe(false);
  });
});
