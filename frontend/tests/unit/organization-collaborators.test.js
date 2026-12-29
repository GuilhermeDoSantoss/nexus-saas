/**
 * The list of the people of an organization by name: the address it is asked for with, and the
 * refusal of the one role that is not answered it.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { LARGEST_PAGE } from '../../src/shared/api/cursor-pager.js';
import { listCollaborators } from '../../src/shared/api/organization-collaborators.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

let scope;

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('listCollaborators', () => {
  it('asks for one page of the people of the organization', async () => {
    const page = { items: [{ identityId: ANA, displayName: 'Ana Souza' }], nextCursor: 'c100' };
    fetch.mockResolvedValue(json(page));

    await expect(listCollaborators(scope, { cursor: null, limit: LARGEST_PAGE })).resolves.toEqual(
      page,
    );

    expect(fetch.mock.calls.at(-1)[0]).toBe(`${BASE}/collaborators?limit=100`);
  });

  it('reports the refusal the role of leitor gets', async () => {
    fetch.mockResolvedValue(
      json(
        { status: 403, code: 'authorization.permission_denied' },
        { status: 403, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    );

    await expect(listCollaborators(scope, { cursor: null, limit: 100 })).rejects.toMatchObject({
      status: 403,
    });
  });
});
