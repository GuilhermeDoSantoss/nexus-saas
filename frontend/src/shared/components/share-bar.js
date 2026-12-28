/**
 * How a whole is split into parts: one thin bar, and under it the list that names each part and
 * says its number.
 *
 * The list is the information; the bar only makes the proportion visible at a glance. That is why
 * the bar is hidden from assistive technology, no number is written on it and the color of a part
 * is never the only thing that tells it: the mark next to each name repeats the color.
 *
 * The bar is SVG because the width of a part comes from data. The content security policy blocks
 * the `style` attribute, and `x` and `width` are attributes of the drawing, not style.
 */
import { el } from '../utils/dom.js';

const SVG = 'http://www.w3.org/2000/svg';

/**
 * The narrowest a part is drawn, in percent of the bar. A single task among a thousand would be
 * thinner than the line that separates two parts, and would look like none at all.
 */
const NARROWEST = 1.5;

/**
 * @typedef {object} SharePart
 * @property {string} label name of the part
 * @property {number} value how much of the whole it is; zero draws nothing on the bar
 * @property {string} tone which color stands for it: the suffix of an `nx-share--…` class
 */

/** The number of a part as the person writes it: "1.250". */
const formatted = (value) => value.toLocaleString('pt-BR');

/** An element of the drawing. */
function svgElement(name, attributes, children = []) {
  const node = document.createElementNS(SVG, name);
  for (const [attribute, value] of Object.entries(attributes)) {
    node.setAttribute(attribute, String(value));
  }
  node.append(...children);
  return node;
}

/**
 * The width of each part, in percent, adding up to 100.
 *
 * Proportional to the values, except that a part thinner than {@link NARROWEST} is widened to it.
 * The other parts give up what the thin ones take, each in proportion to its width, so one that
 * was barely above that width may end a hair below it: still visible, which is what matters.
 *
 * Exported for its tests.
 *
 * @param {number[]} values the parts, none of them negative
 * @returns {number[]} one width per value; all zero when there is nothing to split
 */
export function shareWidths(values) {
  const total = values.reduce((sum, value) => sum + value, 0);
  if (total === 0) {
    return values.map(() => 0);
  }
  const natural = values.map((value) => (value / total) * 100);
  const thin = natural.map((width) => width > 0 && width < NARROWEST);
  const taken = thin.filter(Boolean).length * NARROWEST;
  const wide = natural.reduce((sum, width, index) => (thin[index] ? sum : sum + width), 0);
  return natural.map((width, index) => (thin[index] ? NARROWEST : width * ((100 - taken) / wide)));
}

/**
 * Creates the bar and its list.
 *
 * @param {SharePart[]} parts in the order they are drawn, from the start of the line
 * @returns {HTMLElement[]} the bar and the list, to be placed one after the other
 */
export function shareBar(parts) {
  const widths = shareWidths(parts.map((part) => part.value));
  let start = 0;
  /** @type {Element[]} */
  const drawing = [];
  parts.forEach((part, index) => {
    if (widths[index] === 0) {
      return;
    }
    drawing.push(
      svgElement(
        'rect',
        {
          class: `nx-share--${part.tone}`,
          x: `${start}%`,
          width: `${widths[index]}%`,
          height: '100%',
        },
        // What a mouse resting on the part shows. The list under the bar says the same.
        [svgTitle(`${part.label}: ${formatted(part.value)}`)],
      ),
    );
    if (start > 0) {
      drawing.push(
        svgElement('rect', {
          class: 'nx-share-bar__gap',
          x: `${start}%`,
          width: 2,
          height: '100%',
        }),
      );
    }
    start += widths[index];
  });
  const bar = el('div', { className: 'nx-share-bar' }, [
    svgElement(
      'svg',
      { class: 'nx-share-bar__drawing', 'aria-hidden': 'true', focusable: 'false' },
      drawing,
    ),
  ]);
  const list = el(
    'ul',
    { className: 'nx-share-list' },
    parts.map((part) =>
      el('li', { className: 'nx-share-list__item' }, [
        el('span', { className: 'nx-share-list__name' }, [
          el('span', {
            className: `nx-share-list__mark nx-share--${part.tone}`,
            attrs: { 'aria-hidden': 'true' },
          }),
          part.label,
        ]),
        el('strong', {
          className: 'nx-share-list__value',
          text: formatted(part.value),
        }),
      ]),
    ),
  );
  return [bar, list];
}

/** The text of a part of the drawing, written as text. */
function svgTitle(text) {
  const title = document.createElementNS(SVG, 'title');
  title.textContent = text;
  return title;
}
