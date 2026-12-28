/**
 * The line of details under the name of an entry of a list: when somebody joined, when a project
 * was created, who issued an invitation.
 *
 * Every list writes that line the same way: short parts separated by a middle dot that a screen
 * reader does not read, and every date written for a person and kept for a machine (dates.js).
 */
import { dateElement } from '../utils/dates.js';
import { el } from '../utils/dom.js';

/**
 * A line of secondary text made of parts separated by a middle dot; absent parts are left out.
 *
 * @param {Array<Node | string | null | false>} parts
 * @returns {HTMLElement}
 */
export function metaLine(parts) {
  const present = parts.filter((part) => part !== null && part !== false);
  const children = present.flatMap((part, index) =>
    index === 0 ? [part] : [el('span', { text: ' · ', attrs: { 'aria-hidden': 'true' } }), part],
  );
  return el('p', { className: 'nx-meta-line' }, children);
}

/**
 * A date with the words that say what it is ("Entrou em 12 de jan. de 2027"), or null.
 *
 * @param {string} prefix the words before the date
 * @param {unknown} instant an ISO 8601 instant, as the API sends it
 * @param {{ withTime?: boolean }} [options] `withTime` writes the hour too (dates.js)
 * @returns {HTMLElement | null}
 */
export function dated(prefix, instant, options) {
  const date = dateElement(instant, options);
  return date && el('span', {}, [`${prefix} `, date]);
}
