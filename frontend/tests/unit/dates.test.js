/**
 * Instants of the API written for a person: the day, in the language of the product, with the
 * instant itself kept next to it for a machine, and the hour too where the instant is a limit.
 */
import { describe, expect, it } from 'vitest';
import { dateElement, formatDate, formatDateTime } from '../../src/shared/utils/dates.js';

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
