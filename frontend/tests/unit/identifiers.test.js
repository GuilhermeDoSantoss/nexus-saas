/**
 * A forma de um identificador, conferida antes de ele chegar a um endereço ou a uma requisição: a
 * organização de uma página, e o membro ou o convite que uma requisição nomeia.
 */
import { describe, expect, it } from 'vitest';
import {
  isIdentityId,
  isOrganizationId,
  isResourceId,
} from '../../src/shared/utils/identifiers.js';

describe('isOrganizationId', () => {
  it.each(['7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10', '7F3C1D52-9A4E-4B6F-8D21-0C5E9A7B3F10'])(
    'accepts the canonical form %s',
    (value) => {
      expect(isOrganizationId(value)).toBe(true);
    },
  );

  it.each([
    ['an empty text', ''],
    ['a short name', 'estudio-aurora'],
    ['an identifier without hyphens', '7f3c1d529a4e4b6f8d210c5e9a7b3f10'],
    ['an identifier followed by a path', '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10/members'],
    ['an identifier preceded by a traversal', '../7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10'],
    ['an identifier with a query', '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10?x=1'],
    ['an identifier with surrounding space', ' 7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10 '],
    ['an identifier with a line break', '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10\n'],
    ['an identifier of another version', '019412f4-3b7a-7c1e-8f52-6a9d0e1b2c3d'],
    ['an identifier of another variant', '7f3c1d52-9a4e-4b6f-1d21-0c5e9a7b3f10'],
    ['a number', 42],
    ['null', null],
    ['undefined', undefined],
    ['an object that prints as one', { toString: () => '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10' }],
  ])('refuses %s, for an organization and for a person', (_, value) => {
    expect(isOrganizationId(value)).toBe(false);
    expect(isIdentityId(value)).toBe(false);
  });
});

describe('isIdentityId', () => {
  it('accepts the canonical form of a version 4 UUID, in either letter case', () => {
    expect(isIdentityId('5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60')).toBe(true);
    expect(isIdentityId('5A1F0C2E-7B3D-4C8A-9E6F-1D2C3B4A5F60')).toBe(true);
  });
});

describe('isResourceId', () => {
  it.each([
    '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60',
    '5A1F0C2E-7B3D-4C8A-9E6F-1D2C3B4A5F60',
    // Não só a versão aleatória: um identificador é da versão que o backend tiver gerado.
    '019412f4-3b7a-7c1e-8f52-6a9d0e1b2c3d',
  ])('accepts the canonical form %s', (value) => {
    expect(isResourceId(value)).toBe(true);
  });

  it.each([
    ['an empty text', ''],
    ['a name', 'ana.souza'],
    ['an identifier without hyphens', '5a1f0c2e7b3d4c8a9e6f1d2c3b4a5f60'],
    ['an identifier followed by a path', '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60/role'],
    ['an identifier preceded by a traversal', '../5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60'],
    ['an identifier with a query', '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60?x=1'],
    ['an identifier with an encoded slash', '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60%2Fx'],
    ['an identifier with surrounding space', ' 5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60 '],
    ['an identifier with a line break', '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60\n'],
    ['a number', 42],
    ['null', null],
    ['undefined', undefined],
    ['an object that prints as one', { toString: () => '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60' }],
  ])('refuses %s', (_, value) => {
    expect(isResourceId(value)).toBe(false);
  });
});
