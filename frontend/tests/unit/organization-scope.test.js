/**
 * The scope of an organization: its requests go to that organization only, and once the person
 * left it no answer is delivered, so data of one organization is never drawn into another.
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
 * A fetch whose answer is released by the test.
 *
 * @param {object} [options]
 * @param {boolean} [options.honoursAbort] true, the default, ends the request when its signal
 *   aborts, as a browser does; false keeps it going, which stands for an answer that was already
 *   on its way and that only the scope can keep from being delivered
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

  // The last five start with a slash and would still be sent to another organization's path:
  // the browser resolves dot segments, their encoded forms and backslashes before sending.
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
    // The cancellation does not stop the transport here: the answer of Aurora really arrives,
    // after the person left, and it is the scope that has to withhold it.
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
    // The person switches to another organization while the first answer is on its way.
    aurora.close();
    const current = boreal.request('/projects').then((page) => drawn.push(page));
    calls[0].answer({ items: ['a project of Aurora'] });
    calls[1].answer({ items: ['a project of Boreal'] });
    await Promise.all([late, current]);

    expect(drawn).toEqual([{ items: ['a project of Boreal'] }]);
    expect(lateFailure).toSatisfy(isCancellation);
  });

  it('withholds an answer that had fully arrived when the organization was left', async () => {
    // The body was already read; cancelling the request cannot take it back, the scope must.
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
