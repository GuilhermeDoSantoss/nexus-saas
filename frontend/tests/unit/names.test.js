/**
 * Nomes digitados por pessoas, como a API os guarda e conta: um nome que só difere pelo jeito como
 * foi digitado é um nome só, e por isso não é enviado como mudança nem recusado pelo comprimento.
 */
import { describe, expect, it } from 'vitest';
import { nameLength, normalizeName } from '../../src/shared/utils/names.js';

describe('normalizeName', () => {
  it.each([
    ['  Portal do cliente  ', 'Portal do cliente'],
    ['Portal   do\tcliente', 'Portal do cliente'],
    ['Portal\ndo cliente', 'Portal do cliente'],
    ['   ', ''],
    [null, ''],
    [undefined, ''],
  ])('reads %j as %j', (typed, name) => {
    expect(normalizeName(typed)).toBe(name);
  });

  it('composes characters, so the same name typed two ways is one name', () => {
    expect(normalizeName('Migrac\u0327a\u0303o')).toBe('Migração');
  });
});

describe('nameLength', () => {
  it('counts characters as a person sees them, and not the units a string is stored in', () => {
    expect(nameLength('Aurora')).toBe(6);
    expect(nameLength('😀😀')).toBe(2);
    expect(nameLength('')).toBe(0);
  });
});
