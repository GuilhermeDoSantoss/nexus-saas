/**
 * A mudança do nome de uma organização: a versão que ela nomeia, e o nome conferido antes de ser
 * enviado.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { organizationNameProblem } from '../../src/features/organizations/organization-name.js';
import {
  readOrganization,
  renameOrganization,
} from '../../src/features/organizations/organization-settings-api.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};
const ADDRESS = `/app/api/v1/organizations/${AURORA.id}`;

const versioned = (body, etag) =>
  new Response(JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ETag: etag },
  });

let scope;

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
  document.cookie = 'XSRF-TOKEN=synthetic';
  scope = createOrganizationScope(AURORA.id);
});

describe('readOrganization', () => {
  it('reads the organization with the tag of its version, untouched', async () => {
    fetch.mockResolvedValue(versioned(AURORA, '"3.OWNER"'));

    await expect(readOrganization(scope)).resolves.toEqual({ value: AURORA, etag: '"3.OWNER"' });

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(ADDRESS);
    expect(options.method).toBe('GET');
  });
});

describe('renameOrganization', () => {
  it('sends only the name, on the version the person saw', async () => {
    const renamed = { ...AURORA, name: 'Aurora Digital' };
    fetch.mockResolvedValue(versioned(renamed, '"4.OWNER"'));

    await expect(renameOrganization(scope, 'Aurora Digital', '"3.OWNER"')).resolves.toEqual({
      value: renamed,
      etag: '"4.OWNER"',
    });

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(ADDRESS);
    expect(options.method).toBe('PATCH');
    expect(JSON.parse(options.body)).toEqual({ name: 'Aurora Digital' });
    expect(new Headers(options.headers).get('If-Match')).toBe('"3.OWNER"');
  });
});

describe('organizationNameProblem', () => {
  it('takes a name of up to 150 characters, counted as a person counts them', () => {
    expect(organizationNameProblem('A')).toBeNull();
    expect(organizationNameProblem('a'.repeat(150))).toBeNull();
    expect(organizationNameProblem('🏢'.repeat(150))).toBeNull();
  });

  it('refuses an empty name and a longer one, saying what to do', () => {
    expect(organizationNameProblem('')).toBe('Informe o nome da organização.');
    expect(organizationNameProblem('a'.repeat(151))).toBe('Use até 150 caracteres no nome.');
  });
});
