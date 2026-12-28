/**
 * Who takes part in a project and who may be given a task of it: how much is read to know, where
 * the reading stops, and that a leitor is never offered.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  identifiersOf,
  readAssignableMembers,
  readParticipantIds,
} from '../../src/features/projects/project-people.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const BASE = `/app/api/v1/organizations/${AURORA}`;
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const PARTICIPANTS = `${BASE}/projects/${PORTAL}/members?limit=100`;
const MEMBERS = `${BASE}/members?status=ACTIVE&limit=100`;
const BRUNO = '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';
const CARLA = '6b2e1d3f-8c4e-4d9b-8f70-2e3d4c5b6a71';
const ELISA = '8d403f51-ae60-4fbd-a192-405f6e7d8c93';

const page = (items, nextCursor = null) =>
  new Response(JSON.stringify({ items, nextCursor }), {
    headers: { 'Content-Type': 'application/json' },
  });

const participants = (ids, nextCursor) =>
  page(
    ids.map((identityId) => ({ identityId, assignedAt: '2027-01-08T12:00:00Z' })),
    nextCursor,
  );
const member = (identityId, role) => ({ identityId, role, displayName: 'Nome', status: 'ACTIVE' });

const addresses = () => fetch.mock.calls.map(([address]) => address);

let scope;

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('identifiersOf', () => {
  it('keeps what has the form of an identifier', () => {
    expect(
      identifiersOf({ items: [{ identityId: ANA }, { identityId: 'ana' }, null, {}, ANA] }),
    ).toEqual([ANA]);
  });

  it.each([null, undefined, {}, { items: 'x' }, 7])('answers nobody for %j', (result) => {
    expect(identifiersOf(result)).toEqual([]);
  });
});

describe('readParticipantIds', () => {
  it('reads every page, in the order of the list', async () => {
    fetch
      .mockResolvedValueOnce(participants([BRUNO, ANA], 'c2'))
      .mockResolvedValueOnce(participants([CARLA]));

    const { ids, complete } = await readParticipantIds(scope, PORTAL);

    expect([...ids]).toEqual([BRUNO, ANA, CARLA]);
    expect(complete).toBe(true);
    expect(addresses()).toEqual([PARTICIPANTS, `${PARTICIPANTS}&cursor=c2`]);
  });

  it('stops at ten pages and says that there was more', async () => {
    fetch.mockImplementation(() => Promise.resolve(participants([ANA], 'more')));

    const { complete } = await readParticipantIds(scope, PORTAL);

    expect(complete).toBe(false);
    expect(fetch).toHaveBeenCalledTimes(10);
  });

  it('lets a failure through, for whoever asked to decide', async () => {
    fetch.mockResolvedValue(
      new Response(JSON.stringify({ status: 404, code: 'project.not_found' }), {
        status: 404,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    await expect(readParticipantIds(scope, PORTAL)).rejects.toMatchObject({
      code: 'project.not_found',
    });
  });
});

describe('readAssignableMembers', () => {
  it('answers the participants who are not leitores, and nobody from outside the project', async () => {
    fetch
      .mockResolvedValueOnce(participants([BRUNO, CARLA, ELISA]))
      .mockResolvedValueOnce(
        page([
          member(ANA, 'ADMIN'),
          member(BRUNO, 'OWNER'),
          member(CARLA, 'MEMBER'),
          member(ELISA, 'VIEWER'),
        ]),
      );

    const assignable = await readAssignableMembers(scope, PORTAL);

    expect(assignable.map(({ identityId }) => identityId)).toEqual([BRUNO, CARLA]);
    expect(addresses()).toEqual([PARTICIPANTS, MEMBERS]);
  });

  it('stops reading the members once every participant was found', async () => {
    fetch
      .mockResolvedValueOnce(participants([BRUNO, ELISA]))
      .mockResolvedValueOnce(page([member(BRUNO, 'OWNER')], 'c100'))
      .mockResolvedValueOnce(page([member(ELISA, 'VIEWER')], 'c200'));

    await readAssignableMembers(scope, PORTAL);

    expect(addresses()).toEqual([PARTICIPANTS, MEMBERS, `${MEMBERS}&cursor=c100`]);
  });

  it('asks for no member of a project nobody takes part in', async () => {
    fetch.mockResolvedValueOnce(participants([]));

    await expect(readAssignableMembers(scope, PORTAL)).resolves.toEqual([]);
    expect(addresses()).toEqual([PARTICIPANTS]);
  });

  it('leaves out a participant who is no longer an active member', async () => {
    fetch
      .mockResolvedValueOnce(participants([BRUNO, CARLA]))
      .mockResolvedValueOnce(page([member(BRUNO, 'OWNER')]));

    const assignable = await readAssignableMembers(scope, PORTAL);

    expect(assignable.map(({ identityId }) => identityId)).toEqual([BRUNO]);
  });
});
