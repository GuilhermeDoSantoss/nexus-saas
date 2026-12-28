/**
 * The names of the people of an organization, for a screen that only has identifiers: how much
 * is read, what a person without a name is called, and what never breaks the list the names
 * decorate.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { ApiError } from '../../src/shared/api/problem.js';
import { createPeopleDirectory } from '../../src/features/projects/people-directory.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const BRUNO = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const CARLA = '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71';
const DAVI = '7c3f2e40-9d5f-4eac-9081-3f4e5d6c7b82';

const SESSION = { identityId: BRUNO, displayName: 'Bruno Lima' };

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

/** One page of collaborators as the API answers it. */
const page = (people, nextCursor = null) =>
  json({
    items: people.map(([identityId, displayName]) => ({ identityId, displayName })),
    nextCursor,
  });

const addresses = () => fetch.mock.calls.map(([address]) => address);

let scope;
let leavesPage;

const directoryFor = (options = {}) =>
  createPeopleDirectory({ scope, session: SESSION, offered: true, leavesPage, ...options });

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
  leavesPage = vi.fn(() => false);
});

describe('createPeopleDirectory', () => {
  it('names the people asked for from the list of collaborators', async () => {
    fetch.mockResolvedValue(
      page([
        [ANA, 'Ana Souza'],
        [CARLA, 'Carla Mendes'],
      ]),
    );
    const directory = directoryFor();

    await expect(directory.resolve([ANA, CARLA])).resolves.toBe('named');

    expect(directory.nameOf(ANA)).toBe('Ana Souza');
    expect(directory.knownName(CARLA)).toBe('Carla Mendes');
    expect(addresses()).toEqual([`${BASE}/collaborators?limit=100`]);
  });

  it('reads further pages only while somebody asked for is still unknown', async () => {
    fetch
      .mockResolvedValueOnce(page([[ANA, 'Ana Souza']], 'c100'))
      .mockResolvedValueOnce(page([[CARLA, 'Carla Mendes']], 'c200'))
      .mockResolvedValueOnce(page([[DAVI, 'Davi Rocha']]));
    const directory = directoryFor();

    await directory.resolve([ANA]);
    expect(fetch).toHaveBeenCalledTimes(1);

    await directory.resolve([ANA, CARLA]);
    expect(addresses()).toEqual([
      `${BASE}/collaborators?limit=100`,
      `${BASE}/collaborators?limit=100&cursor=c100`,
    ]);

    // Already known: nothing is asked for again while the page is open.
    await directory.resolve([CARLA, ANA]);
    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('stops at the end of the list and shows who is not in it by the end of the identifier', async () => {
    fetch.mockResolvedValue(page([[ANA, 'Ana Souza']]));
    const directory = directoryFor();

    await directory.resolve([DAVI]);
    // Somebody without a name is not a failure to read the names.
    await expect(directory.resolve([DAVI])).resolves.toBe('named');

    expect(fetch).toHaveBeenCalledTimes(1);
    expect(directory.knownName(DAVI)).toBeNull();
    expect(directory.nameOf(DAVI)).toBe('Pessoa (final 7b82)');
  });

  it('reads at most ten pages, however long the list is', async () => {
    let next = 0;
    fetch.mockImplementation(() => {
      next += 100;
      return Promise.resolve(page([], `c${next}`));
    });
    const directory = directoryFor();

    await directory.resolve([DAVI]);
    await directory.resolve([DAVI]);

    expect(fetch).toHaveBeenCalledTimes(10);
  });

  it('shows a person who never signed in with a name by the end of the identifier', async () => {
    fetch.mockResolvedValue(
      page([
        [ANA, null],
        [CARLA, '   '],
      ]),
    );
    const directory = directoryFor();

    await directory.resolve([ANA, CARLA]);

    expect(directory.knownName(ANA)).toBeNull();
    expect(directory.nameOf(ANA)).toBe('Pessoa (final 5f60)');
    expect(directory.nameOf(CARLA)).toBe('Pessoa (final 6a71)');
    // Known to have no name: not a reason to read the list again.
    await directory.resolve([ANA, CARLA]);
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('takes the name of the signed-in person from the session, without a request', () => {
    const directory = directoryFor();

    expect(directory.nameOf(BRUNO)).toBe('Bruno Lima');
    expect(fetch).not.toHaveBeenCalled();
  });

  it('asks for nothing when the role is not answered the names, and says so', async () => {
    const directory = directoryFor({ offered: false });

    await expect(directory.resolve([ANA, BRUNO])).resolves.toBe('not-offered');

    expect(fetch).not.toHaveBeenCalled();
    expect(directory.nameOf(ANA)).toBe('Pessoa (final 5f60)');
    // The person's own name is theirs to see, whatever the role.
    expect(directory.nameOf(BRUNO)).toBe('Bruno Lima');
  });

  it('keeps a failed read to itself: the names stay unknown and the list is shown anyway', async () => {
    fetch.mockResolvedValueOnce(problem(503, 'platform.dependency_unavailable'));
    const directory = directoryFor();

    await expect(directory.resolve([ANA])).resolves.toBe('unavailable');

    expect(directory.nameOf(ANA)).toBe('Pessoa (final 5f60)');
    expect(leavesPage).toHaveBeenCalledTimes(1);
  });

  it('tries again the next time names are asked for', async () => {
    fetch
      .mockResolvedValueOnce(problem(503, 'platform.dependency_unavailable'))
      .mockResolvedValueOnce(page([[ANA, 'Ana Souza']]));
    const directory = directoryFor();

    await expect(directory.resolve([ANA])).resolves.toBe('unavailable');
    await expect(directory.resolve([ANA])).resolves.toBe('named');

    expect(directory.nameOf(ANA)).toBe('Ana Souza');
  });

  it('hands back the refusal that is news about the whole page', async () => {
    fetch.mockResolvedValue(problem(403, 'tenant.suspended'));
    leavesPage.mockReturnValue(true);
    const directory = directoryFor();

    await expect(directory.resolve([ANA])).rejects.toBeInstanceOf(ApiError);

    expect(leavesPage.mock.calls[0][0]).toMatchObject({ code: 'tenant.suspended' });
  });

  it("hands back a cancellation, which is nobody's failure", async () => {
    const controller = new AbortController();
    fetch.mockImplementation(
      (_, { signal }) =>
        new Promise((_resolve, reject) => {
          signal.addEventListener('abort', () => reject(signal.reason));
        }),
    );
    const directory = directoryFor();

    const resolving = directory.resolve([ANA], controller.signal);
    controller.abort();

    await expect(resolving).rejects.toMatchObject({ name: 'AbortError' });
    expect(leavesPage).not.toHaveBeenCalled();
  });

  /** The participants and the five columns of the board ask for names at the same moment. */
  it('reads a page once for everybody who asks while it is on its way', async () => {
    let answer;
    fetch.mockImplementation(
      () =>
        new Promise((resolve) => {
          answer = resolve;
        }),
    );
    const directory = directoryFor();

    const asked = [[ANA], [CARLA], [ANA, CARLA]].map((ids) => directory.resolve(ids));
    answer(
      page([
        [ANA, 'Ana Souza'],
        [CARLA, 'Carla Mendes'],
      ]),
    );

    await expect(Promise.all(asked)).resolves.toEqual(['named', 'named', 'named']);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(directory.nameOf(CARLA)).toBe('Carla Mendes');
  });

  it('goes on reading for the others when one of them stops waiting', async () => {
    let answer;
    let requestSignal;
    fetch.mockImplementation(
      (_, { signal }) =>
        new Promise((resolve) => {
          answer = resolve;
          requestSignal = signal;
        }),
    );
    const directory = directoryFor();
    const leaving = new AbortController();

    const left = directory.resolve([ANA], leaving.signal);
    const stayed = directory.resolve([ANA]);
    leaving.abort();
    await expect(left).rejects.toMatchObject({ name: 'AbortError' });
    expect(requestSignal.aborted).toBe(false);
    answer(page([[ANA, 'Ana Souza']]));

    await expect(stayed).resolves.toBe('named');
    expect(directory.nameOf(ANA)).toBe('Ana Souza');
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('learns the names of a page a screen read for its own purpose', async () => {
    const directory = directoryFor();

    directory.learn([
      { identityId: ANA.toUpperCase(), displayName: ' Ana Souza ' },
      { identityId: 'not-an-id', displayName: 'Ninguém' },
      null,
    ]);
    await directory.resolve([ANA]);

    expect(fetch).not.toHaveBeenCalled();
    expect(directory.nameOf(ANA)).toBe('Ana Souza');
    expect(directory.knownName('not-an-id')).toBeNull();
  });

  it.each([null, undefined, 7, {}])(
    'answers a generic label for %j, which is no identifier',
    (id) => {
      const directory = directoryFor();

      expect(directory.knownName(id)).toBeNull();
      expect(directory.nameOf(id)).toBe('Pessoa');
    },
  );

  it('answers the same names when its functions are passed around on their own', async () => {
    fetch.mockResolvedValue(page([[ANA, 'Ana Souza']]));
    const { resolve, nameOf, knownName } = directoryFor();

    await resolve([ANA]);

    expect(nameOf(ANA)).toBe('Ana Souza');
    expect(knownName(ANA)).toBe('Ana Souza');
  });
});
