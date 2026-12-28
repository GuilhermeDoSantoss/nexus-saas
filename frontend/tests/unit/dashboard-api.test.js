/**
 * Contract of the readings of the overview: which address each one asks, and that the day of the
 * person travels with the question about late tasks.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { readLatestEvents, readSummary } from '../../src/features/dashboard/dashboard-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const scope = createOrganizationScope(AURORA);

const answer = (body) =>
  fetch.mockResolvedValue(
    new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json' } }),
  );

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
});

describe('readSummary', () => {
  it('asks for the numbers of the organization on the day of the person', async () => {
    const summary = { scope: 'ORGANIZATION', activeMembers: 6 };
    answer(summary);

    await expect(readSummary(scope, { today: '2027-01-20' })).resolves.toEqual(summary);

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(`${BASE}/summary?today=2027-01-20`);
    expect(options.method).toBe('GET');
  });
});

describe('readLatestEvents', () => {
  it('asks for a bounded number of events', async () => {
    const page = { items: [], nextCursor: null };
    answer(page);

    await expect(readLatestEvents(scope, { limit: 8 })).resolves.toEqual(page);

    expect(fetch.mock.calls[0][0]).toBe(`${BASE}/audit?limit=8`);
  });
});
