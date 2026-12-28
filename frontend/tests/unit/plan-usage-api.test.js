/**
 * Contract of the usage of the plan: one read, through the scope of the organization.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { readUsage } from '../../src/shared/api/plan-usage-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
});

describe('readUsage', () => {
  it('reads the usage of the plan of the organization', async () => {
    const usage = {
      plan: 'FREE',
      activeProjectLimit: 5,
      activeProjects: 2,
      slotsLeft: 3,
      overLimit: false,
      asOf: '2027-01-20T12:00:00Z',
    };
    fetch.mockResolvedValue(
      new Response(JSON.stringify(usage), { headers: { 'Content-Type': 'application/json' } }),
    );

    await expect(readUsage(createOrganizationScope(AURORA))).resolves.toEqual(usage);

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(`/app/api/v1/organizations/${AURORA}/usage`);
    expect(options.method).toBe('GET');
  });
});
