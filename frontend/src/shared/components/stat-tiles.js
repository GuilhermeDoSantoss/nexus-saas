/**
 * The numbers that open a page: one cell per number, with what it counts and what it covers.
 *
 * Shared by the overview of an organization and by the page of its plan. Each cell is a term and
 * its descriptions in a list of definitions, so a screen reader ties the number to its label
 * instead of reading loose numbers. A number that asks for action has a sign next to it and a note
 * that says what the matter is: the color alone never says it.
 */
import { TriangleAlert } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * @typedef {object} Tile
 * @property {string} label what is counted
 * @property {number} value the number
 * @property {string} note what the number covers, or what it means
 * @property {boolean} [attention] true for a number that asks for action: it is drawn with a
 *   warning sign, and its note says what the matter is
 * @property {{ label: string, href: string }} [link] where the items counted are
 */

/**
 * A count as the person writes it: "1.250".
 *
 * @param {number} count
 * @returns {string}
 */
export const formatCount = (count) => count.toLocaleString('pt-BR');

/** One number, with its label and its note. */
function tile({ label, value, note, attention, link }) {
  return el(
    'div',
    { className: `nx-stats__item${attention ? ' nx-stats__item--attention' : ''}` },
    [
      el('dt', { className: 'nx-stats__label', text: label }),
      el('dd', { className: 'nx-stats__value' }, [
        attention && icon(TriangleAlert, { className: 'nx-stats__sign' }),
        formatCount(value),
      ]),
      el('dd', { className: 'nx-stats__note', text: note }),
      link &&
        el('dd', { className: 'nx-stats__more' }, [
          el('a', { text: link.label, attrs: { href: link.href } }),
        ]),
    ],
  );
}

/**
 * The cells of a card. The card that holds them needs the class `nx-stats-card`: the arrangement
 * of the cells follows its width (components.css).
 *
 * @param {Tile[]} tiles
 * @param {object} [options]
 * @param {boolean} [options.inset] true when the card has something above or below the numbers:
 *   the cells are then separated from it by a line, and leave the corners of the card alone
 * @returns {HTMLElement}
 */
export function statTiles(tiles, { inset = false } = {}) {
  return el('dl', { className: `nx-stats${inset ? ' nx-stats--inset' : ''}` }, tiles.map(tile));
}
