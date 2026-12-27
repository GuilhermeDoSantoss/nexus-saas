/**
 * Organization contract of the interface: the person's list, the creation and the read of one.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  createOrganization,
  listMyOrganizations,
  readOrganization,
} from '../../src/shared/api/organizations-api.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { UNEXPECTED_RESPONSE_CODE } from '../../src/shared/api/problem.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};
const BOREAL = {
  id: '1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed',
  name: 'Boreal',
  slug: 'boreal',
  status: 'SUSPENDED',
  role: 'VIEWER',
};

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

/** A refusal as the backend sends it: Problem Details, with the code the interface reads. */
const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
});

describe('listMyOrganizations', () => {
  it('answers the organizations in the order the backend listed them', async () => {
    fetch.mockResolvedValue(json({ items: [AURORA, BOREAL] }));

    await expect(listMyOrganizations()).resolves.toEqual([AURORA, BOREAL]);
    expect(fetch.mock.calls[0][0]).toBe('/app/api/v1/organizations');
    expect(fetch.mock.calls[0][1].method).toBe('GET');
  });

  it('answers an empty list for a person who belongs to no organization', async () => {
    fetch.mockResolvedValue(json({ items: [] }));

    await expect(listMyOrganizations()).resolves.toEqual([]);
  });

  it.each([
    ['no list', {}],
    ['a list that is not one', { items: 'none' }],
    ['a body that is not an object', null],
    ['an entry without identifier', { items: [{ ...AURORA, id: undefined }] }],
    // An identifier that is not one would be written into the address of a page.
    ['an entry whose identifier is a path', { items: [{ ...AURORA, id: '../../logout' }] }],
    ['an entry without name', { items: [AURORA, { ...BOREAL, name: null }] }],
    ['an entry without short name', { items: [{ ...AURORA, slug: 7 }] }],
    ['an entry that is not an object', { items: [null] }],
  ])('refuses an answer with %s instead of drawing it', async (_, body) => {
    fetch.mockResolvedValue(json(body));

    await expect(listMyOrganizations()).rejects.toMatchObject({
      status: 200,
      code: UNEXPECTED_RESPONSE_CODE,
    });
  });

  it('lets the refusal of the backend through', async () => {
    fetch.mockResolvedValue(problem(503, 'platform.dependency_unavailable'));

    await expect(listMyOrganizations()).rejects.toMatchObject({
      status: 503,
      code: 'platform.dependency_unavailable',
    });
  });
});

describe('createOrganization', () => {
  it('posts the name and the short name with the idempotency key and the CSRF token', async () => {
    fetch.mockResolvedValue(
      json({ id: AURORA.id, name: AURORA.name, slug: AURORA.slug }, { status: 201 }),
    );
    const key = `key-${'k'.repeat(20)}`;

    await expect(
      createOrganization(
        { name: AURORA.name, slug: AURORA.slug, ignored: 'x' },
        { idempotencyKey: key },
      ),
    ).resolves.toEqual({ id: AURORA.id, name: AURORA.name, slug: AURORA.slug });

    const [path, options] = fetch.mock.calls[0];
    expect(path).toBe('/app/api/v1/organizations');
    expect(options.method).toBe('POST');
    expect(options.headers['Idempotency-Key']).toBe(key);
    expect(options.headers['X-XSRF-TOKEN']).toBe('token-1');
    // Only the two fields of the contract travel, whatever else the caller's object carries.
    expect(JSON.parse(options.body)).toEqual({ name: AURORA.name, slug: AURORA.slug });
  });

  it('lets a refusal through with its code, for the form to place', async () => {
    fetch.mockResolvedValue(problem(409, 'organization.slug_unavailable'));

    await expect(
      createOrganization(AURORA, { idempotencyKey: `key-${'k'.repeat(20)}` }),
    ).rejects.toMatchObject({ status: 409, code: 'organization.slug_unavailable' });
  });
});

describe('readOrganization', () => {
  it('reads the organization of the scope and no other', async () => {
    fetch.mockResolvedValue(json(AURORA, { headers: { ETag: '"3"' } }));
    const scope = createOrganizationScope(AURORA.id);

    await expect(readOrganization(scope)).resolves.toEqual(AURORA);
    expect(fetch.mock.calls[0][0]).toBe(`/app/api/v1/organizations/${AURORA.id}`);
  });
});
