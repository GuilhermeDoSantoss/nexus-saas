/**
 * Amounts in cents written as reais. The expected texts carry the space that does not break the
 * line, which is what keeps the symbol and the number together on a narrow screen.
 */
import { describe, expect, it } from 'vitest';
import { formatReais } from '../../src/shared/utils/money.js';

describe('formatReais', () => {
  it.each([
    [4990, 'R$\u00a049,90'],
    [0, 'R$\u00a00,00'],
    [5, 'R$\u00a00,05'],
    [100, 'R$\u00a01,00'],
    [123456, 'R$\u00a01.234,56'],
  ])('writes %i cents', (cents, text) => {
    expect(formatReais(cents)).toBe(text);
  });

  it.each([
    ['a fraction of a cent', 49.9],
    ['a text', '4990'],
    ['no number', NaN],
    ['nothing', undefined],
  ])('refuses %s instead of writing a rounded or invalid price', (_, value) => {
    expect(() => formatReais(value)).toThrow(TypeError);
  });
});
