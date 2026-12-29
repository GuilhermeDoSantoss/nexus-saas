/**
 * Instants of the API written for a person: the day, in the language of the product, with the
 * instant itself kept next to it for a machine, and the hour too where the instant is a limit.
 *
 * And days of the calendar, which are the same day for everybody. Reading one as an instant goes
 * unnoticed where the clock of the machine is UTC, which is where the pipeline runs: those rules
 * are tested in time zones on both sides of it.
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

/** The hour of an instant on the clock of the machine running the test: "09:03". */
function localHour(instant) {
  const date = new Date(instant);
  const two = (value) => String(value).padStart(2, '0');
  return `${two(date.getHours())}:${two(date.getMinutes())}`;
}

describe('formatDate', () => {
  it('writes the day in the language of the product', () => {
    // Noon in UTC is the same day in every time zone a test machine may be in.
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
    // A number would be read as milliseconds since 1970: never what the API meant.
    ['a number', 1800000000000],
    ['an object', {}],
  ])('answers null for %s instead of an invalid date', (_, value) => {
    expect(formatDate(value)).toBeNull();
  });
});

describe('formatDateTime', () => {
  /**
   * The expected hour is computed on the clock of this machine, by another route than the
   * formatter under test: the assertion holds in every time zone and still fails if the hour is
   * left out, shifted or written in another shape.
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
  // Minutes to add to the clock of the place, in January, to have the one of UTC.
  ['America/Sao_Paulo', 180],
  ['UTC', 0],
  ['Pacific/Auckland', -780],
])('a day of the calendar for a person in %s', (zone, minutesToUtc) => {
  let dates;

  beforeEach(async () => {
    vi.stubEnv('TZ', zone);
    // The formatters are built, with the time zone of the moment, when the module is loaded.
    vi.resetModules();
    dates = await import('../../src/shared/utils/dates.js');
    // Without this, a run whose clock did not follow would prove nothing and still pass.
    expect(new Date(2027, 0, 12).getTimezoneOffset()).toBe(minutesToUtc);
  });

  afterEach(() => vi.unstubAllEnvs());

  it('is written as the day it was given', () => {
    expect(dates.formatCalendarDay('2027-01-12')).toBe('12 de jan. de 2027');
    // Read as an instant, the first day of a year is still the year before west of Greenwich.
    expect(dates.formatCalendarDay('2027-01-01')).toBe('1 de jan. de 2027');
    expect(dates.formatCalendarDay('2028-02-29')).toBe('29 de fev. de 2028');
  });

  it('is today by the clock of the person, in the form the API writes a day', () => {
    // Built from local parts: the last minute of a day and the first of the next one.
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

    // In São Paulo the clocks went forward at midnight: the day started at one in the morning.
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
