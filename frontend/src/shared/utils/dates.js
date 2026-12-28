/**
 * Instants of the API, written for a person.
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
