/**
 * The list of the members of an organization, read by the screen of the people and by the choice
 * of who does a task: the path, the query and what a refusal becomes.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { listMembers } from '../../src/shared/api/organization-members.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

/** A refusal as the backend sends it: Problem Details, with the code the interface reads. */
const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

/** What the last request was sent with. */
const sent = () => {
  const [address, options] = fetch.mock.calls.at(-1);
  return { address, method: options.method };
};

let scope;

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('listMembers', () => {
  it('asks for one page of the memberships in a status', async () => {
    const page = { items: [], nextCursor: null };
    fetch.mockResolvedValue(json(page));

    await expect(
      listMembers(scope, { status: 'ACTIVE', cursor: null, limit: 25 }),
    ).resolves.toEqual(page);

    expect(sent().address).toBe(`${BASE}/members?status=ACTIVE&limit=25`);
    expect(sent().method).toBe('GET');
  });

  it('sends the cursor of the page, encoded, and the other status', async () => {
    fetch.mockResolvedValue(json({ items: [], nextCursor: null }));

    await listMembers(scope, { status: 'REVOKED', cursor: 'a+b/c=', limit: 10 });

    expect(sent().address).toBe(`${BASE}/members?status=REVOKED&limit=10&cursor=a%2Bb%2Fc%3D`);
  });

  it('is cancelled by the signal of the caller', async () => {
    const controller = new AbortController();
    fetch.mockImplementation(
      (_, { signal }) =>
        new Promise((_resolve, reject) => {
          signal.addEventListener('abort', () => reject(signal.reason));
        }),
    );

    const reading = listMembers(scope, {
      status: 'ACTIVE',
      cursor: null,
      limit: 25,
      signal: controller.signal,
    });
    controller.abort();

    await expect(reading).rejects.toMatchObject({ name: 'AbortError' });
  });

  it('reports the refusal of a role that may not list members', async () => {
    fetch.mockResolvedValue(problem(403, 'authorization.permission_denied'));

    await expect(
      listMembers(scope, { status: 'ACTIVE', cursor: null, limit: 25 }),
    ).rejects.toMatchObject({ status: 403, code: 'authorization.permission_denied' });
  });
});
