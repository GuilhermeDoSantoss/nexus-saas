/**
 * What a change of role brings besides the role itself, said before the person confirms.
 *
 * The sentences follow rules the backend applies in the same transaction as the change
 * (docs/architecture/INVITATIONS.md, section 12, and MEMBER_ADMINISTRATION.md): invitations issued
 * by whoever loses the authority to invite are revoked, and whoever becomes leitor has their open
 * tasks unassigned. Every pair of roles is checked, because a consequence left unsaid cannot be
 * undone by changing the role back.
 */
import { describe, expect, it } from 'vitest';
import { roleChangeConsequences } from '../../src/features/members/role-change.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const ALL_INVITATIONS = 'Os convites pendentes que esta pessoa emitiu são revogados.';
const OWNER_INVITATIONS =
  'Os convites pendentes para o papel de proprietário que esta pessoa emitiu são revogados.';
const TASKS =
  'As tarefas abertas atribuídas a esta pessoa em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.';

/** The consequences of every change between two different roles, written out. */
const EXPECTED = {
  OWNER: {
    ADMIN: [OWNER_INVITATIONS],
    MANAGER: [ALL_INVITATIONS],
    MEMBER: [ALL_INVITATIONS],
    VIEWER: [ALL_INVITATIONS, TASKS],
  },
  ADMIN: {
    OWNER: [],
    MANAGER: [ALL_INVITATIONS],
    MEMBER: [ALL_INVITATIONS],
    VIEWER: [ALL_INVITATIONS, TASKS],
  },
  MANAGER: { OWNER: [], ADMIN: [], MEMBER: [], VIEWER: [TASKS] },
  MEMBER: { OWNER: [], ADMIN: [], MANAGER: [], VIEWER: [TASKS] },
  VIEWER: { OWNER: [], ADMIN: [], MANAGER: [], MEMBER: [] },
};

const CHANGES = ROLE_CODES.flatMap((from) =>
  ROLE_CODES.filter((to) => to !== from).map((to) => [from, to, EXPECTED[from][to]]),
);

describe('roleChangeConsequences', () => {
  it('covers the 20 changes between two different roles', () => {
    expect(CHANGES).toHaveLength(20);
  });

  it.each(CHANGES)('from %s to %s', (from, to, consequences) => {
    expect(roleChangeConsequences({ from, to, self: false })).toEqual(consequences);
  });

  it.each(ROLE_CODES)('says nothing while the role chosen is still %s', (role) => {
    expect(roleChangeConsequences({ from: role, to: role, self: false })).toEqual([]);
    expect(roleChangeConsequences({ from: role, to: role, self: true })).toEqual([]);
  });

  it('says nothing while no role is chosen', () => {
    expect(roleChangeConsequences({ from: 'ADMIN', to: null, self: false })).toEqual([]);
  });

  it('speaks to the person when the role changed is their own, and says it is immediate', () => {
    expect(roleChangeConsequences({ from: 'OWNER', to: 'VIEWER', self: true })).toEqual([
      'Os convites pendentes que você emitiu são revogados.',
      'As tarefas abertas atribuídas a você em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.',
      'Você está mudando o seu próprio papel: a mudança vale na hora, e só quem tiver autoridade para isso poderá desfazê-la.',
    ]);
    expect(roleChangeConsequences({ from: 'OWNER', to: 'ADMIN', self: true })).toEqual([
      'Os convites pendentes para o papel de proprietário que você emitiu são revogados.',
      'Você está mudando o seu próprio papel: a mudança vale na hora, e só quem tiver autoridade para isso poderá desfazê-la.',
    ]);
  });

  it('warns about a change to the own role even when it brings nothing else', () => {
    expect(roleChangeConsequences({ from: 'MANAGER', to: 'MEMBER', self: true })).toEqual([
      'Você está mudando o seu próprio papel: a mudança vale na hora, e só quem tiver autoridade para isso poderá desfazê-la.',
    ]);
  });
});
