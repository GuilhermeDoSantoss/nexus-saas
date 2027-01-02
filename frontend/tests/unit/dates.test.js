/**
 * Instantes da API escritos para uma pessoa: o dia, na língua do produto, com o próprio instante
 * guardado ao lado para uma máquina, e também a hora onde o instante é um limite.
 *
 * E dias do calendário, que são o mesmo dia para todos. Ler um como instante passa despercebido
 * onde o relógio da máquina é UTC, que é onde o pipeline roda: essas regras são testadas em fusos
 * dos dois lados dele.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  calendarDayBounds,
  calendarDayElement,
  dateElement,
  formatCalendarDay,
  formatDate,
  formatDateTime,
} from '../../src/shared/utils/dates.js';

/** A hora de um instante no relógio da máquina que roda o teste: "09:03". */
function localHour(instant) {
  const date = new Date(instant);
  const two = (value) => String(value).padStart(2, '0');
  return `${two(date.getHours())}:${two(date.getMinutes())}`;
}

describe('formatDate', () => {
  it('writes the day in the language of the product', () => {
    // O meio-dia em UTC é o mesmo dia em todo fuso em que uma máquina de teste possa estar.
    expect(formatDate('2027-01-12T12:00:00Z')).toBe('12 de jan. de 2027');
  });

  it('reads an instant with fractions of a second and an offset', () => {
    expect(formatDate('2026-12-03T12:30:15.123456+00:00')).toBe('3 de dez. de 2026');
  });

  it.each([
    ['null', null],
    ['undefined', undefined],
    ['an empty text', ''],
    ['a text that is no instant', 'amanhã'],
    // Um número seria lido como milissegundos desde 1970: nunca é o que a API quis dizer.
    ['a number', 1800000000000],
    ['an object', {}],
  ])('answers null for %s instead of an invalid date', (_, value) => {
    expect(formatDate(value)).toBeNull();
  });
});

describe('formatDateTime', () => {
  /**
   * A hora esperada é calculada no relógio desta máquina, por outro caminho que não o do formatador
   * em teste: a asserção vale em todo fuso e ainda reprova se a hora for omitida, deslocada ou
   * escrita em outra forma.
   */
  it('writes the hour after the day, on the clock of the person', () => {
    const instant = '2027-01-12T14:03:00Z';

    expect(formatDateTime(instant)).toBe(`${formatDate(instant)}, ${localHour(instant)}`);
    expect(formatDateTime(instant)).toMatch(/^\d{1,2} de jan\. de 2027, \d{2}:03$/);
  });

  it.each([
    ['null', null],
    ['undefined', undefined],
    ['an empty text', ''],
    ['a text that is no instant', 'amanhã'],
    ['a number', 1800000000000],
  ])('answers null for %s instead of an invalid date', (_, value) => {
    expect(formatDateTime(value)).toBeNull();
  });
});

describe('dateElement', () => {
  it('is a time element with the day as text and the instant for a machine', () => {
    const element = dateElement('2027-01-12T12:00:00Z');

    expect(element.tagName).toBe('TIME');
    expect(element.textContent).toBe('12 de jan. de 2027');
    expect(element.getAttribute('datetime')).toBe('2027-01-12T12:00:00Z');
  });

  it('writes the hour too when asked, for a limit the person acts by', () => {
    const instant = '2027-01-19T14:03:00Z';
    const element = dateElement(instant, { withTime: true });

    expect(element.tagName).toBe('TIME');
    expect(element.textContent).toBe(`${formatDate(instant)}, ${localHour(instant)}`);
    expect(element.getAttribute('datetime')).toBe(instant);
  });

  it.each([null, undefined, '', 'amanhã'])('answers no element for %j', (value) => {
    expect(dateElement(value)).toBeNull();
    expect(dateElement(value, { withTime: true })).toBeNull();
  });
});

describe.each([
  // Os minutos a somar ao relógio do lugar, em janeiro, para ter o de UTC.
  ['America/Sao_Paulo', 180],
  ['UTC', 0],
  ['Pacific/Auckland', -780],
])('a day of the calendar for a person in %s', (zone, minutesToUtc) => {
  let dates;

  beforeEach(async () => {
    vi.stubEnv('TZ', zone);
    // Os formatadores são criados, com o fuso do momento, quando o módulo é carregado.
    vi.resetModules();
    dates = await import('../../src/shared/utils/dates.js');
    // Sem isto, uma execução cujo relógio não acompanhasse não provaria nada e ainda passaria.
    expect(new Date(2027, 0, 12).getTimezoneOffset()).toBe(minutesToUtc);
  });

  afterEach(() => vi.unstubAllEnvs());

  it('is written as the day it was given', () => {
    expect(dates.formatCalendarDay('2027-01-12')).toBe('12 de jan. de 2027');
    // Lido como instante, o primeiro dia de um ano ainda é o ano anterior a oeste de Greenwich.
    expect(dates.formatCalendarDay('2027-01-01')).toBe('1 de jan. de 2027');
    expect(dates.formatCalendarDay('2028-02-29')).toBe('29 de fev. de 2028');
  });

  it('is today by the clock of the person, in the form the API writes a day', () => {
    // Montado com partes locais: o último minuto de um dia e o primeiro do seguinte.
    expect(dates.today(new Date(2027, 0, 9, 23, 59))).toBe('2027-01-09');
    expect(dates.today(new Date(2027, 0, 10, 0, 0))).toBe('2027-01-10');
    expect(dates.today(new Date(2027, 11, 31, 23, 59))).toBe('2027-12-31');
    expect(dates.today(new Date(2028, 0, 1, 0, 0))).toBe('2028-01-01');
  });

  it('is the current day when no moment is given', () => {
    expect(dates.today()).toBe(dates.today(new Date()));
  });
});

describe('formatCalendarDay', () => {
  it('writes the first and the last year the API takes', () => {
    expect(formatCalendarDay('1000-01-01')).toBe('1 de jan. de 1000');
    expect(formatCalendarDay('9999-12-31')).toBe('31 de dez. de 9999');
  });

  it.each([
    ['a day that does not exist', '2027-02-30'],
    ['a month that does not exist', '2027-13-01'],
    ['a year the browser would move to another century', '0050-01-01'],
    ['an instant', '2027-01-12T12:00:00Z'],
    ['a day in another order', '12/01/2027'],
    ['an empty text', ''],
    ['null', null],
    ['undefined', undefined],
    ['a number', 20270112],
  ])('answers null for %s', (_, value) => {
    expect(formatCalendarDay(value)).toBeNull();
    expect(calendarDayElement(value)).toBeNull();
    expect(calendarDayBounds(value)).toBeNull();
  });
});

describe('calendarDayBounds', () => {
  afterEach(() => vi.unstubAllEnvs());

  it.each([
    ['America/Sao_Paulo', '2027-01-12T03:00:00.000Z', '2027-01-13T03:00:00.000Z'],
    ['UTC', '2027-01-12T00:00:00.000Z', '2027-01-13T00:00:00.000Z'],
    ['Pacific/Auckland', '2027-01-11T11:00:00.000Z', '2027-01-12T11:00:00.000Z'],
  ])('goes from one midnight to the next, for a person in %s', (zone, start, end) => {
    vi.stubEnv('TZ', zone);

    expect(calendarDayBounds('2027-01-12')).toEqual({ start, end });
  });

  it('ends where the next day starts, also across a month and a year', () => {
    vi.stubEnv('TZ', 'America/Sao_Paulo');

    expect(calendarDayBounds('2026-12-31').end).toBe(calendarDayBounds('2027-01-01').start);
    expect(calendarDayBounds('2027-02-28').end).toBe(calendarDayBounds('2027-03-01').start);
  });

  it('has the hours the day really has when the clocks change', () => {
    const hours = ({ start, end }) => (Date.parse(end) - Date.parse(start)) / 3_600_000;
    vi.stubEnv('TZ', 'America/New_York');

    expect(hours(calendarDayBounds('2027-03-14'))).toBe(23);
    expect(hours(calendarDayBounds('2027-11-07'))).toBe(25);

    // Em São Paulo os relógios adiantavam à meia-noite: o dia começava à uma da manhã.
    vi.stubEnv('TZ', 'America/Sao_Paulo');
    expect(calendarDayBounds('2018-11-04')).toEqual({
      start: '2018-11-04T03:00:00.000Z',
      end: '2018-11-05T02:00:00.000Z',
    });
  });
});

describe('calendarDayElement', () => {
  it('is a time element that keeps the day as the API wrote it', () => {
    const element = calendarDayElement('2027-01-12');

    expect(element.tagName).toBe('TIME');
    expect(element.textContent).toBe('12 de jan. de 2027');
    expect(element.getAttribute('datetime')).toBe('2027-01-12');
  });
});
