/**
 * O contrato de projetos da interface: os caminhos, as consultas, os corpos e os cabeçalhos de
 * versão com que cada requisição é enviada.
 *
 * Toda requisição passa pelo escopo de uma organização, então o endereço é conferido inteiro: a
 * organização do escopo está em todos eles, e um identificador que não é um nunca vira parte de um
 * caminho. Uma mudança em um projeto nomeia a versão sobre a qual foi feita, e é isso que impede
 * uma pessoa de sobrescrever outra em silêncio.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  addParticipant,
  archiveProject,
  createProject,
  listParticipants,
  listProjectHistory,
  listProjects,
  readProject,
  removeParticipant,
  updateProject,
} from '../../src/features/projects/projects-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

/** Uma recusa como o backend a envia: Problem Details, com o código que a interface lê. */
const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

const noContent = () => new Response(null, { status: 204 });

/** Com o que a última requisição foi enviada. */
const sent = () => {
  const [address, options] = fetch.mock.calls.at(-1);
  const headers = new Headers(options.headers);
  return {
    address,
    method: options.method,
    body: options.body === undefined ? undefined : JSON.parse(options.body),
    csrf: headers.get('X-XSRF-TOKEN'),
    ifMatch: headers.get('If-Match'),
  };
};

const project = (overrides = {}) => ({
  id: PORTAL,
  name: 'Portal do cliente',
  description: null,
  status: 'ACTIVE',
  createdAt: '2027-01-08T12:00:00Z',
  updatedAt: '2027-01-08T12:00:00Z',
  ...overrides,
});

let scope;

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('listProjects', () => {
  it('asks for one page of the projects, with no filter the contract does not have', async () => {
    const page = { items: [project()], nextCursor: null };
    fetch.mockResolvedValue(json(page));

    await expect(listProjects(scope, { cursor: null, limit: 25 })).resolves.toEqual(page);

    expect(sent().address).toBe(`${BASE}/projects?limit=25`);
    expect(sent().method).toBe('GET');
  });

  it('sends the cursor of the page, encoded', async () => {
    fetch.mockResolvedValue(json({ items: [], nextCursor: null }));

    await listProjects(scope, { cursor: 'a+b/c=', limit: 10 });

    expect(sent().address).toBe(`${BASE}/projects?limit=10&cursor=a%2Bb%2Fc%3D`);
  });
});

describe('createProject', () => {
  it('sends the name and the description with the CSRF token', async () => {
    const created = project({ description: 'Entregas do cliente.' });
    fetch.mockResolvedValue(json(created, { status: 201, headers: { ETag: '"1.abc"' } }));

    await expect(
      createProject(scope, { name: 'Portal do cliente', description: 'Entregas do cliente.' }),
    ).resolves.toEqual(created);

    expect(sent()).toMatchObject({
      address: `${BASE}/projects`,
      method: 'POST',
      body: { name: 'Portal do cliente', description: 'Entregas do cliente.' },
      csrf: 'token-1',
    });
  });

  it('leaves an absent description out of the body', async () => {
    fetch.mockResolvedValue(json(project(), { status: 201 }));

    await createProject(scope, { name: 'Portal do cliente', description: null });

    expect(sent().body).toEqual({ name: 'Portal do cliente' });
  });

  it('reports the refusal of a plan with no slot left', async () => {
    fetch.mockResolvedValue(problem(409, 'entitlements.quota_exceeded'));

    await expect(
      createProject(scope, { name: 'Sexto projeto', description: null }),
    ).rejects.toMatchObject({ status: 409, code: 'entitlements.quota_exceeded' });
  });

  it('sends a creation once: nothing is repeated on a failure without an answer', async () => {
    fetch.mockRejectedValue(new TypeError('network'));

    await expect(
      createProject(scope, { name: 'Portal do cliente', description: null }),
    ).rejects.toMatchObject({ status: 0 });

    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('readProject', () => {
  it('answers the project with the tag of the version read', async () => {
    fetch.mockResolvedValue(json(project(), { headers: { ETag: '"3.abc"' } }));

    await expect(readProject(scope, PORTAL)).resolves.toEqual({
      value: project(),
      etag: '"3.abc"',
    });

    expect(sent().address).toBe(`${BASE}/projects/${PORTAL}`);
    expect(sent().method).toBe('GET');
  });

  it('reports a project that is not there for this person', async () => {
    fetch.mockResolvedValue(problem(404, 'project.not_found'));

    await expect(readProject(scope, PORTAL)).rejects.toMatchObject({
      status: 404,
      code: 'project.not_found',
    });
  });

  it.each(['', '../usage', 'not-an-id', `${PORTAL}/members`, null])(
    'never asks for an address made of %j',
    (id) => {
      expect(() => readProject(scope, id)).toThrow(TypeError);
      expect(fetch).not.toHaveBeenCalled();
    },
  );
});

describe('updateProject', () => {
  it('sends only the changes, on the version the person saw', async () => {
    const stored = project({ name: 'Portal de clientes' });
    fetch.mockResolvedValue(json(stored, { headers: { ETag: '"4.abc"' } }));

    await expect(
      updateProject(scope, PORTAL, { name: 'Portal de clientes' }, '"3.abc"'),
    ).resolves.toEqual({ value: stored, etag: '"4.abc"' });

    expect(sent()).toEqual({
      address: `${BASE}/projects/${PORTAL}`,
      method: 'PATCH',
      body: { name: 'Portal de clientes' },
      csrf: 'token-1',
      ifMatch: '"3.abc"',
    });
  });

  it('sends null to remove the description', async () => {
    fetch.mockResolvedValue(json(project(), { headers: { ETag: '"4.abc"' } }));

    await updateProject(scope, PORTAL, { description: null }, '"3.abc"');

    expect(sent().body).toEqual({ description: null });
  });

  it('reports a version that is no longer the current one, and sends nothing again', async () => {
    fetch.mockResolvedValue(problem(412, 'project.version_mismatch'));

    await expect(
      updateProject(scope, PORTAL, { name: 'Portal de clientes' }, '"3.abc"'),
    ).rejects.toMatchObject({ status: 412, code: 'project.version_mismatch' });

    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('archiveProject', () => {
  it('archives on the version the person saw', async () => {
    fetch.mockResolvedValue(noContent());

    await archiveProject(scope, PORTAL, '"3.abc"');

    expect(sent()).toMatchObject({
      address: `${BASE}/projects/${PORTAL}`,
      method: 'DELETE',
      csrf: 'token-1',
      ifMatch: '"3.abc"',
    });
    expect(sent().body).toBeUndefined();
  });

  it('reports a project that changed meanwhile', async () => {
    fetch.mockResolvedValue(problem(412, 'project.version_mismatch'));

    await expect(archiveProject(scope, PORTAL, '"3.abc"')).rejects.toMatchObject({
      status: 412,
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('participants', () => {
  it('asks for one page of the participants of a project', async () => {
    const page = {
      items: [{ identityId: ANA, assignedAt: '2027-01-08T12:00:00Z' }],
      nextCursor: null,
    };
    fetch.mockResolvedValue(json(page));

    await expect(listParticipants(scope, PORTAL, { cursor: 'c50', limit: 50 })).resolves.toEqual(
      page,
    );

    expect(sent().address).toBe(`${BASE}/projects/${PORTAL}/members?limit=50&cursor=c50`);
  });

  it('adds a person with a PUT that carries no body and no version', async () => {
    fetch.mockResolvedValue(noContent());

    await addParticipant(scope, PORTAL, ANA);

    expect(sent()).toEqual({
      address: `${BASE}/projects/${PORTAL}/members/${ANA}`,
      method: 'PUT',
      body: undefined,
      csrf: 'token-1',
      ifMatch: null,
    });
  });

  it('removes a participant with a DELETE', async () => {
    fetch.mockResolvedValue(noContent());

    await removeParticipant(scope, PORTAL, ANA);

    expect(sent()).toMatchObject({
      address: `${BASE}/projects/${PORTAL}/members/${ANA}`,
      method: 'DELETE',
      csrf: 'token-1',
    });
  });

  it.each([
    ['add', addParticipant],
    ['remove', removeParticipant],
  ])('never sends a %s for an identifier that is none', (_, change) => {
    expect(() => change(scope, PORTAL, '../../members')).toThrow(TypeError);
    expect(() => change(scope, 'projects', ANA)).toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('reports a person who is no longer a member of the organization', async () => {
    fetch.mockResolvedValue(problem(404, 'project.member_not_found'));

    await expect(addParticipant(scope, PORTAL, ANA)).rejects.toMatchObject({
      code: 'project.member_not_found',
    });
  });
});

describe('listProjectHistory', () => {
  it('asks for one page of what happened to the project, with no filter the contract does not have', async () => {
    const page = { items: [], nextCursor: null };
    fetch.mockImplementation(async () => json(page));

    await expect(listProjectHistory(scope, PORTAL, { cursor: null, limit: 25 })).resolves.toEqual(
      page,
    );
    expect(sent().address).toBe(`${BASE}/projects/${PORTAL}/history?limit=25`);
    expect(sent().method).toBe('GET');

    await listProjectHistory(scope, PORTAL, { cursor: 'c25', limit: 25 });
    expect(sent().address).toBe(`${BASE}/projects/${PORTAL}/history?limit=25&cursor=c25`);
  });

  it('can be called off by whoever asked', async () => {
    fetch.mockImplementation(
      (address, { signal }) =>
        new Promise((resolve, reject) => {
          signal.addEventListener('abort', () => reject(signal.reason));
        }),
    );
    const reading = new AbortController();
    const asked = listProjectHistory(scope, PORTAL, {
      cursor: null,
      limit: 25,
      signal: reading.signal,
    });
    reading.abort();

    await expect(asked).rejects.toBe(reading.signal.reason);
  });

  it('never asks for a project that is no identifier', () => {
    expect(() => listProjectHistory(scope, '../audit', { cursor: null, limit: 25 })).toThrow(
      TypeError,
    );
    expect(fetch).not.toHaveBeenCalled();
  });
});
