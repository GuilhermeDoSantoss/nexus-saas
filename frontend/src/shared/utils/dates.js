/**
 * Dates of the API, written for a person: instants, and days of the calendar.
 *
 * The API sends every instant in ISO 8601, in UTC (`2027-01-12T14:03:00Z`). A screen shows the
 * day, in the language of the product and in the time zone of the browser, which is where the
 * person is: "12 de jan. de 2027". The machine-readable instant stays next to the text, in the
 * `datetime` attribute of a `<time>` element, so nothing is lost by showing only the day.
 *
 * The day is enough for what happened. For a limit the person acts by (an invitation is accepted
 * until an instant, not until the end of a day) the hour is written too: "12 de jan. de 2027,
 * 11:03". Said without it, the screen would promise hours the backend does not give.
 *
 * A due date is not an instant. The API sends it as a day of the calendar (`2027-01-12`), with no
 * hour and no time zone, and it is the same day for everybody. Read as an instant it would be
 * midnight in UTC, which in Brazil is still the evening of the day before: the screen would show,
 * and count as late, the wrong day. The functions for a day never go through an instant.
 *
 * One use goes the other way: a person asks for what happened between two days, and the API takes
 * instants. A day then becomes the instants at which it starts and ends where the person is.
 *
 * The formatter is the browser's (`Intl`), not a table of month names kept here: it follows the
 * conventions of the language, and it costs no dependency.
 */
import { el } from './dom.js';

const DAY = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'medium' });
const DAY_AND_TIME = new Intl.DateTimeFormat('pt-BR', { dateStyle: 'medium', timeStyle: 'short' });

/** The instant a text of the API names, or null when it names none. */
function instantOf(value) {
  if (typeof value !== 'string') {
    return null;
  }
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date;
}

/**
 * The day of an instant, in the person's language and time zone.
 *
 * @param {unknown} instant an ISO 8601 instant, as the API sends it
 * @returns {string | null} the day ("12 de jan. de 2027"), or null when the value is not an
 *   instant: a screen then leaves the date out instead of showing "Invalid Date"
 */
export function formatDate(instant) {
  const date = instantOf(instant);
  return date === null ? null : DAY.format(date);
}

/**
 * The day and the hour of an instant, in the person's language and time zone.
 *
 * @param {unknown} instant an ISO 8601 instant, as the API sends it
 * @returns {string | null} the day and the hour ("12 de jan. de 2027, 11:03"), or null when the
 *   value is not an instant
 */
export function formatDateTime(instant) {
  const date = instantOf(instant);
  return date === null ? null : DAY_AND_TIME.format(date);
}

/**
 * A `<time>` element for an instant: the day as text, the instant itself in `datetime`.
 *
 * @param {unknown} instant an ISO 8601 instant, as the API sends it
 * @param {object} [options]
 * @param {boolean} [options.withTime] true writes the hour after the day, for a limit the person
 *   acts by
 * @returns {HTMLElement | null} the element, or null when the value is not an instant
 */
export function dateElement(instant, { withTime = false } = {}) {
  const text = withTime ? formatDateTime(instant) : formatDate(instant);
  return text === null
    ? null
    : el('time', { text, attrs: { datetime: /** @type {string} */ (instant) } });
}

/** A day of the calendar as the API writes one: four digits of year, month and day. */
const CALENDAR_DAY = /^(\d{4})-(\d{2})-(\d{2})$/;

/**
 * The first moment of a day of the calendar where the person is.
 *
 * Built from its parts, in the time zone of the browser, and not by parsing the text, which would
 * give midnight in UTC. Where the clocks skip midnight (the start of daylight saving time in some
 * places), it is the first hour the day has.
 *
 * @param {unknown} day the day as the API writes it, `AAAA-MM-DD`
 * @returns {Date | null} null when the value names no day of the calendar
 */
function startOf(day) {
  const parts = typeof day === 'string' ? CALENDAR_DAY.exec(day) : null;
  if (parts === null) {
    return null;
  }
  const [year, month, date] = parts.slice(1).map(Number);
  const local = new Date(year, month - 1, date);
  // A day that does not exist (30 de fevereiro) would silently become another one.
  const exists =
    local.getFullYear() === year && local.getMonth() === month - 1 && local.getDate() === date;
  return exists ? local : null;
}

/**
 * A day of the calendar as text ("12 de jan. de 2027").
 *
 * @param {unknown} day the day as the API sends it, `AAAA-MM-DD`
 * @returns {string | null} the day, the same in every time zone, or null when the value names no
 *   day of the calendar
 */
export function formatCalendarDay(day) {
  const start = startOf(day);
  return start === null ? null : DAY.format(start);
}

/**
 * The instants between which a day passes where the person is: the first moment of the day, and
 * the first moment of the next one, which is no longer part of it.
 *
 * The end is the start of the next day and not "24 hours later": a day in which the clocks change
 * has 23 or 25.
 *
 * @param {unknown} day the day, `AAAA-MM-DD`
 * @returns {{ start: string, end: string } | null} two ISO 8601 instants in UTC, as the API takes
 *   them, or null when the value names no day of the calendar
 */
export function calendarDayBounds(day) {
  const start = startOf(day);
  if (start === null) {
    return null;
  }
  const end = new Date(start.getFullYear(), start.getMonth(), start.getDate() + 1);
  return { start: start.toISOString(), end: end.toISOString() };
}

/**
 * A `<time>` element for a day of the calendar.
 *
 * @param {unknown} day the day as the API sends it, `AAAA-MM-DD`
 * @returns {HTMLElement | null} the element, or null when the value names no day
 */
export function calendarDayElement(day) {
  const text = formatCalendarDay(day);
  return text === null
    ? null
    : el('time', { text, attrs: { datetime: /** @type {string} */ (day) } });
}

/**
 * Today, where the person is, written as the API writes a day. Two days written this way compare
 * as text in the order of the calendar.
 *
 * @param {Date} [now] the moment to take the day of; defaults to the current one
 * @returns {string} `AAAA-MM-DD`
 */
export function today(now = new Date()) {
  const pad = (number, length) => String(number).padStart(length, '0');
  return `${pad(now.getFullYear(), 4)}-${pad(now.getMonth() + 1, 2)}-${pad(now.getDate(), 2)}`;
}
