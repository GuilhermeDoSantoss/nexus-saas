/**
 * O endereço com que a trilha de auditoria é pedida: todo filtro viaja com o nome que o contrato
 * lhe dá, e o que não foi escolhido não é enviado.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { listAuditEvents } from '../../src/shared/api/audit-trail.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const TRAIL = `/app/api/v1/organizations/${AURORA}/audit`;
const PAGE = { items: [], nextCursor: null };

let scope;

beforeEach(() => {
  scope = createOrganizationScope(AURORA);
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValue(
        new Response(JSON.stringify(PAGE), { headers: { 'Content-Type': 'application/json' } }),
      ),
  );
});

describe('listAuditEvents', () => {
  it('asks for a bounded number of the latest events', async () => {
    await expect(listAuditEvents(scope, { limit: 8 })).resolves.toEqual(PAGE);

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(`${TRAIL}?limit=8`);
    expect(options.method).toBe('GET');
  });

  it('sends every filter under the name of the contract', async () => {
    await listAuditEvents(scope, {
      action: 'project.archived',
      resourceType: 'project',
      resourceId: PORTAL,
      from: '2027-01-01T03:00:00.000Z',
      to: '2027-02-01T03:00:00.000Z',
      cursor: 'abc_-9',
      limit: 25,
    });

    const { pathname, searchParams } = new URL(fetch.mock.calls[0][0], 'https://nexus.test');
    expect(pathname).toBe(TRAIL);
    expect(Object.fromEntries(searchParams)).toEqual({
      action: 'project.archived',
      resourceType: 'project',
      resourceId: PORTAL,
      from: '2027-01-01T03:00:00.000Z',
      to: '2027-02-01T03:00:00.000Z',
      cursor: 'abc_-9',
      limit: '25',
    });
  });

  it('does not send a filter that was not chosen', async () => {
    await listAuditEvents(scope, {
      action: null,
      resourceType: 'task',
      resourceId: null,
      from: null,
      to: null,
      cursor: null,
      limit: 25,
    });

    const { searchParams } = new URL(fetch.mock.calls[0][0], 'https://nexus.test');
    expect(Object.fromEntries(searchParams)).toEqual({ resourceType: 'task', limit: '25' });
  });
});
