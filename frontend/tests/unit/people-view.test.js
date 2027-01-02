/**
 * O que a lista de membros e a de convites compartilham: como uma pessoa é nomeada e como um papel
 * é escrito.
 */
import { describe, expect, it } from 'vitest';
import { nameOf, roleBadge } from '../../src/features/members/people-view.js';

describe('nameOf', () => {
  const ID = '9e514062-bf71-40ce-b2a3-51607f8e9da4';

  it('is the name the person signed in with', () => {
    expect(nameOf({ identityId: ID, displayName: 'Ana Souza' })).toBe('Ana Souza');
    expect(nameOf({ identityId: ID, displayName: '  Ana Souza ' })).toBe('Ana Souza');
  });

  it.each([null, undefined, '', '   ', 42])(
    'tells apart a person whose name is %j by the end of the identifier',
    (displayName) => {
      expect(nameOf({ identityId: ID, displayName })).toBe('Pessoa sem nome (final 9da4)');
    },
  );

  it('still names a person when the identifier is missing too', () => {
    expect(nameOf({ identityId: undefined, displayName: null })).toBe('Pessoa sem nome');
  });

  it('says that a member without a name was removed, which is why the name is gone', () => {
    expect(nameOf({ identityId: ID, displayName: null, status: 'REVOKED' })).toBe(
      'Pessoa removida (final 9da4)',
    );
    expect(nameOf({ identityId: undefined, displayName: null, status: 'REVOKED' })).toBe(
      'Pessoa removida',
    );
    // Um nome que veio é mostrado, seja qual for a situação.
    expect(nameOf({ identityId: ID, displayName: 'Ana Souza', status: 'REVOKED' })).toBe(
      'Ana Souza',
    );
    expect(nameOf({ identityId: ID, displayName: null, status: 'ACTIVE' })).toBe(
      'Pessoa sem nome (final 9da4)',
    );
  });
});

describe('roleBadge', () => {
  it('writes the role in the words of the interface', () => {
    expect(roleBadge('MANAGER').textContent).toBe('Gestor');
    expect(roleBadge('OWNER').textContent).toBe('Proprietário');
  });
});
