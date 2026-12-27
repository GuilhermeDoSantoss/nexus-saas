/**
 * Empty state: what a list or a panel shows when there is nothing in it.
 *
 * An empty area must say why it is empty and what the person can do next; a blank space reads as
 * a failure to load. It never imitates data: no sample rows, no placeholder numbers.
 */
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * Creates an empty state.
 *
 * @param {object} options
 * @param {import('lucide').IconNode} options.iconNode icon that represents the missing content
 * @param {string} options.title short statement of the situation
 * @param {string} [options.description] what it means and what to do next
 * @param {Array<Node>} [options.actions] buttons or links offered to the person
 * @param {1 | 2 | 3} [options.headingLevel] level of the title in the outline of the page: 1 when
 *   the empty state is all the page has to show, and so is its main heading; 2 directly under the
 *   page's main heading; 3 inside a section that has its own; defaults to 3
 * @returns {HTMLElement} the block, to be placed where the content would be
 */
export function emptyState({ iconNode, title, description, actions = [], headingLevel = 3 }) {
  return el('div', { className: 'nx-empty-state' }, [
    el('span', { className: 'nx-empty-state__icon' }, [
      icon(iconNode, { className: 'nx-icon--lg' }),
    ]),
    el(`h${headingLevel}`, { className: 'nx-empty-state__title', text: title }),
    description && el('p', { className: 'nx-empty-state__description', text: description }),
    actions.length > 0 && el('div', { className: 'nx-empty-state__actions' }, actions),
  ]);
}
