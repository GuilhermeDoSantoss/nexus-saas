/** The form of an organization identifier, checked before it reaches an address or a request. */
import { describe, expect, it } from 'vitest';
import { isOrganizationId } from '../../src/shared/utils/identifiers.js';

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
    ['a number', 42],
    ['null', null],
    ['undefined', undefined],
    ['an object that prints as one', { toString: () => '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10' }],
  ])('refuses %s', (_, value) => {
    expect(isOrganizationId(value)).toBe(false);
  });
});
