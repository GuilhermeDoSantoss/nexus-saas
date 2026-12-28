/**
 * One entry of a detail list: what the fact is, and its value.
 *
 * Goes inside a `<dl class="nx-detail-list">`, whose layout is in layout.css. The pair is written in
 * one place because the wrapping `<div>` matters twice: it is what the layout aligns, and it keeps
 * each term with its own value for a screen reader.
 */
import { el } from '../utils/dom.js';

/**
 * Creates one entry.
 *
 * @param {string} term what the fact is
 * @param {Node | string | Array<Node | string | null | false>} value the value; text is written as
 *   text, because it may be something another person typed
 * @param {{ className?: string }} [options] classes the value needs besides the shared one
 * @returns {HTMLElement}
 */
export function detailItem(term, value, { className = '' } = {}) {
  return el('div', {}, [
    el('dt', { className: 'nx-detail-list__term', text: term }),
    el(
      'dd',
      { className: ['nx-detail-list__value', className].filter(Boolean).join(' ') },
      [value].flat(),
    ),
  ]);
}
