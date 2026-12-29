/**
 * Names typed by people, as the API stores and counts them: a name that only differs by how it was
 * typed is one name, so it is neither sent as a change nor refused for its length.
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
