/**
 * O contrato de membros e convites da interface: os caminhos, as consultas e os corpos com que cada
 * requisição é enviada, e como a resposta à criação de um convite vira um link.
 *
 * Toda requisição passa pelo escopo de uma organização, então o endereço é conferido inteiro: a
 * organização do escopo está em cada um deles, e um identificador que não é um nunca vira um
 * segmento de um caminho.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from '../../src/shared/api/problem.js';
import {
  changeMemberRole,
  createInvitation,
  listInvitations,
  removeMember,
  revokeInvitation,
} from '../../src/features/members/members-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const INVITATION = 'c0a80101-0000-4000-8000-000000000001';

/** Um token da forma certa, montado para que nenhum literal deste arquivo pareça um segredo. */
const TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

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
  return {
    address,
    method: options.method,
    body: options.body === undefined ? undefined : JSON.parse(options.body),
    csrf: new Headers(options.headers).get('X-XSRF-TOKEN'),
  };
};

let scope;

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('changeMemberRole', () => {
  it('sends the new role, and nothing else, to the member', async () => {
    fetch.mockResolvedValue(json({ identityId: ANA, role: 'MANAGER' }));

    await expect(changeMemberRole(scope, ANA, 'MANAGER')).resolves.toEqual({
      identityId: ANA,
      role: 'MANAGER',
    });

    expect(sent()).toEqual({
      address: `${BASE}/members/${ANA}`,
      method: 'PATCH',
      body: { role: 'MANAGER' },
      csrf: 'token-1',
    });
  });

  it.each([
    [409, 'organization.last_owner'],
    [409, 'organization.membership_already_revoked'],
    [409, 'organization.membership_changed_concurrently'],
    [404, 'organization.member_not_found'],
    [403, 'authorization.permission_denied'],
    [403, 'tenant.suspended'],
  ])('reports the refusal %i %s by its code', async (status, code) => {
    fetch.mockResolvedValue(problem(status, code));

    await expect(changeMemberRole(scope, ANA, 'VIEWER')).rejects.toMatchObject({ status, code });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('is never repeated when it ends without an answer', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));

    await expect(changeMemberRole(scope, ANA, 'VIEWER')).rejects.toMatchObject({
      outcomeUnknown: true,
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('removeMember', () => {
  it('deletes the membership of the member', async () => {
    fetch.mockResolvedValue(noContent());

    await removeMember(scope, ANA);

    expect(sent()).toEqual({
      address: `${BASE}/members/${ANA}`,
      method: 'DELETE',
      body: undefined,
      csrf: 'token-1',
    });
  });

  it('reports the refusal to remove the only proprietário', async () => {
    fetch.mockResolvedValue(problem(409, 'organization.last_owner'));

    await expect(removeMember(scope, ANA)).rejects.toMatchObject({
      status: 409,
      code: 'organization.last_owner',
    });
  });
});

describe('listInvitations', () => {
  it('asks for one page, with no filter the contract does not have', async () => {
    const page = { items: [], nextCursor: 'next' };
    fetch.mockResolvedValue(json(page));

    await expect(listInvitations(scope, { cursor: null, limit: 25 })).resolves.toEqual(page);

    expect(sent().address).toBe(`${BASE}/invitations?limit=25`);
    expect(sent().method).toBe('GET');
  });

  it('sends the cursor of the page', async () => {
    fetch.mockResolvedValue(json({ items: [], nextCursor: null }));

    await listInvitations(scope, { cursor: 'next', limit: 25 });

    expect(sent().address).toBe(`${BASE}/invitations?limit=25&cursor=next`);
  });
});

describe('createInvitation', () => {
  const created = {
    id: INVITATION,
    email: 'gabriela.nunes@example.com',
    role: 'MEMBER',
    status: 'PENDING',
    createdAt: '2027-01-20T12:00:00Z',
    expiresAt: '2027-01-27T12:00:00Z',
    token: TOKEN,
  };

  it('sends the address and the role, and answers the link to deliver', async () => {
    fetch.mockResolvedValue(json(created, { status: 201 }));

    await expect(
      createInvitation(scope, { email: 'gabriela.nunes@example.com', role: 'MEMBER' }),
    ).resolves.toEqual({
      email: 'gabriela.nunes@example.com',
      role: 'MEMBER',
      expiresAt: '2027-01-27T12:00:00Z',
      link: `${window.location.origin}/invitation#token=${TOKEN}`,
    });

    expect(sent()).toEqual({
      address: `${BASE}/invitations`,
      method: 'POST',
      body: { email: 'gabriela.nunes@example.com', role: 'MEMBER' },
      csrf: 'token-1',
    });
  });

  it('answers the address as the backend stored it, not as it was typed', async () => {
    fetch.mockResolvedValue(json(created, { status: 201 }));

    const invitation = await createInvitation(scope, {
      email: 'Gabriela.Nunes@Example.com',
      role: 'MEMBER',
    });

    expect(invitation.email).toBe('gabriela.nunes@example.com');
  });

  it('hands the token to nobody but the link', async () => {
    fetch.mockResolvedValue(json(created, { status: 201 }));

    const invitation = await createInvitation(scope, { email: created.email, role: 'MEMBER' });

    expect(Object.keys(invitation).sort()).toEqual(['email', 'expiresAt', 'link', 'role']);
    expect(Object.values(invitation).filter((value) => String(value).includes(TOKEN))).toEqual([
      invitation.link,
    ]);
  });

  it.each([
    ['no token', { ...created, token: undefined }],
    ['a token that is not text', { ...created, token: 42 }],
    ['a token of another form', { ...created, token: 'short' }],
    ['a token that carries an address', { ...created, token: `${TOKEN}&next=//example.com` }],
    ['no address', { ...created, email: undefined }],
    ['a body that is not an object', null],
  ])('reports an answer with %s as a creation whose outcome is unknown', async (_, body) => {
    fetch.mockResolvedValue(json(body, { status: 201 }));

    const failure = await createInvitation(scope, { email: created.email, role: 'MEMBER' }).catch(
      (error) => error,
    );

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      status: 201,
      code: UNEXPECTED_RESPONSE_CODE,
      // O convite pode existir: a pessoa é orientada a olhar a lista, e não a tentar de novo.
      outcomeUnknown: true,
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it.each([
    [409, 'invitation.already_pending'],
    [400, 'invitation.invalid_email'],
    [400, 'organization.invalid_member_role'],
    [403, 'authorization.permission_denied'],
    [409, 'organization.membership_changed_concurrently'],
  ])('reports the refusal %i %s by its code', async (status, code) => {
    fetch.mockResolvedValue(problem(status, code));

    await expect(
      createInvitation(scope, { email: created.email, role: 'MEMBER' }),
    ).rejects.toMatchObject({ status, code, outcomeUnknown: false });
  });
});

describe('revokeInvitation', () => {
  it('deletes the invitation', async () => {
    fetch.mockResolvedValue(noContent());

    await revokeInvitation(scope, INVITATION);

    expect(sent()).toEqual({
      address: `${BASE}/invitations/${INVITATION}`,
      method: 'DELETE',
      body: undefined,
      csrf: 'token-1',
    });
  });

  it.each([
    [409, 'invitation.not_pending'],
    [404, 'invitation.not_found'],
  ])('reports the refusal %i %s by its code', async (status, code) => {
    fetch.mockResolvedValue(problem(status, code));

    await expect(revokeInvitation(scope, INVITATION)).rejects.toMatchObject({ status, code });
  });
});

/**
 * Um identificador que chega a um caminho vem de uma resposta. O que não for um identificador é
 * recusado antes de existir qualquer requisição, e assim não pode apontar outro recurso nem outra
 * rota.
 */
describe('identifiers in a path', () => {
  const NOT_IDENTIFIERS = [
    '',
    'ana',
    `${ANA}/../../${AURORA}`,
    `../invitations/${INVITATION}`,
    `${ANA}?status=REVOKED`,
    `${ANA}%2F..`,
    null,
    undefined,
    42,
  ];

  it.each(NOT_IDENTIFIERS)('changeMemberRole sends nothing for %j', (id) => {
    expect(() => changeMemberRole(scope, id, 'VIEWER')).toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it.each(NOT_IDENTIFIERS)('removeMember sends nothing for %j', (id) => {
    expect(() => removeMember(scope, id)).toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it.each(NOT_IDENTIFIERS)('revokeInvitation sends nothing for %j', (id) => {
    expect(() => revokeInvitation(scope, id)).toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });
});
