/**
 * A linha de detalhes abaixo do nome de um item de uma lista: as partes, o separador e as datas
 * dela.
 */
import { describe, expect, it } from 'vitest';
import { dated, metaLine } from '../../src/shared/components/meta-line.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';

describe('dated', () => {
  it('writes the day after its prefix, with the instant kept for a machine', () => {
    const element = dated('Entrou em', '2027-01-12T12:00:00Z');

    expect(element.textContent).toBe('Entrou em 12 de jan. de 2027');
    expect(element.querySelector('time').getAttribute('datetime')).toBe('2027-01-12T12:00:00Z');
  });

  it('writes the hour too when the instant is a limit', () => {
    const instant = '2027-01-19T14:03:00Z';

    expect(dated('Vence em', instant, { withTime: true }).textContent).toBe(
      `Vence em ${formatDateTime(instant)}`,
    );
  });

  it.each([null, undefined, 'amanhã'])('answers nothing for %j', (instant) => {
    expect(dated('Saiu em', instant)).toBeNull();
  });
});

describe('metaLine', () => {
  it('joins what is present with a separator a screen reader does not read', () => {
    const line = metaLine([
      dated('Criado em', '2027-01-12T12:00:00Z'),
      null,
      false,
      dated('Vence em', '2027-01-19T12:00:00Z'),
    ]);

    expect(line.textContent).toBe('Criado em 12 de jan. de 2027 · Vence em 19 de jan. de 2027');
    const separators = [...line.querySelectorAll('[aria-hidden="true"]')];
    expect(separators.map((node) => node.textContent)).toEqual([' · ']);
  });

  it('is an empty line, with no stray separator, when nothing is present', () => {
    expect(metaLine([null, false]).textContent).toBe('');
  });
});
