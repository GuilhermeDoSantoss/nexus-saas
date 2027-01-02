/**
 * O nome curto de uma organização: a sugestão feita a partir do nome e a conferência feita antes da
 * requisição. Quem decide é o backend; estas evitam que o formulário envie o que ele recusaria.
 */
import { describe, expect, it } from 'vitest';
import {
  SLUG_MAX_LENGTH,
  SLUG_MIN_LENGTH,
  isValidSlug,
  suggestSlug,
} from '../../src/features/organizations/slug.js';

describe('suggestSlug', () => {
  it.each([
    ['Estúdio Aurora', 'estudio-aurora'],
    ['  Agência   Lume  Digital ', 'agencia-lume-digital'],
    ['Ação & Reação Ltda.', 'acao-reacao-ltda'],
    ['São João / Filial 2', 'sao-joao-filial-2'],
    ['ÀÉÎÕÜ Ç ñ', 'aeiou-c-n'],
    ['--Nexus--', 'nexus'],
    ['R&D', 'r-d'],
    ['', ''],
    ['!!!', ''],
    ['東京', ''],
  ])('of %j is %j', (name, expected) => {
    expect(suggestSlug(name)).toBe(expected);
  });

  it('stops at the longest short name the backend accepts, never ending in a hyphen', () => {
    const suggestion = suggestSlug(`${'a'.repeat(62)} bcd`);

    expect(suggestion).toBe('a'.repeat(62));
    expect(suggestSlug('a'.repeat(200))).toHaveLength(SLUG_MAX_LENGTH);
  });

  it('suggests only what the check accepts, or what is too short for it', () => {
    for (const name of ['Estúdio Aurora', 'São João / Filial 2', 'a'.repeat(200), 'R&D']) {
      expect(isValidSlug(suggestSlug(name))).toBe(true);
    }
  });
});

describe('isValidSlug', () => {
  it.each(['abc', 'estudio-aurora', 'a1-b2-c3', '123', 'a'.repeat(SLUG_MAX_LENGTH)])(
    'accepts %j',
    (slug) => {
      expect(isValidSlug(slug)).toBe(true);
    },
  );

  it.each([
    ['shorter than the minimum', 'a'.repeat(SLUG_MIN_LENGTH - 1)],
    ['longer than the maximum', 'a'.repeat(SLUG_MAX_LENGTH + 1)],
    ['an upper-case letter', 'Estudio'],
    ['an accent', 'estúdio'],
    ['a space', 'estudio aurora'],
    ['an underscore', 'estudio_aurora'],
    ['a leading hyphen', '-estudio'],
    ['a trailing hyphen', 'estudio-'],
    ['two hyphens in a row', 'estudio--aurora'],
    ['a line break at the end', 'estudio\n'],
    ['nothing', ''],
  ])('refuses %s', (_, slug) => {
    expect(isValidSlug(slug)).toBe(false);
  });
});
