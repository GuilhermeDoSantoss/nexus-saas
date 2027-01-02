/**
 * O que uma troca de papel traz além do próprio papel, dito antes de a pessoa confirmar.
 *
 * As frases seguem regras que o backend aplica na mesma transação da troca
 * (docs/architecture/INVITATIONS.md, seção 12, e MEMBER_ADMINISTRATION.md): os convites emitidos
 * por quem perde a autoridade de convidar são revogados, e quem vira leitor tem as tarefas em
 * aberto desatribuídas. Todo par de papéis é conferido, porque uma consequência não dita não se
 * desfaz trocando o papel de volta.
 */
import { describe, expect, it } from 'vitest';
import { roleChangeConsequences } from '../../src/features/members/role-change.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const ALL_INVITATIONS = 'Os convites pendentes que esta pessoa emitiu são revogados.';
const OWNER_INVITATIONS =
  'Os convites pendentes para o papel de proprietário que esta pessoa emitiu são revogados.';
const TASKS =
  'As tarefas abertas atribuídas a esta pessoa em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.';

/** As consequências de toda troca entre dois papéis diferentes, escritas por extenso. */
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
