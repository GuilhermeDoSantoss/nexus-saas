/**
 * One person in a list of people: the members of an organization, the participants of a project,
 * the people who can be added to one.
 *
 * Every list writes a person the same way: the avatar, the name, a mark on the entry of whoever
 * is looking, a line of details when there is one, and at the end what the list says about the
 * person or offers to do.
 */
import { el } from '../utils/dom.js';
import { avatar } from './avatar.js';

/**
 * Creates the entry of a person.
 *
 * @param {object} options
 * @param {string} options.name what the person is shown by; may come from the API and is
 *   inserted as text
 * @param {string | null | undefined} options.knownName the display name of the person when there
 *   is one, for the initials of the avatar: a stand-in such as "Pessoa (final 1a2b)" has none
 * @param {boolean} options.self whether the entry is of the signed-in person
 * @param {Node | null} [options.details] the line under the name
 * @param {Array<Node | null | undefined | false>} [options.aside] what comes at the end of the
 *   entry; the place is left out when nothing is given
 * @returns {HTMLElement} the `<li>` of the entry
 */
export function personEntry({ name, knownName, self, details = null, aside = [] }) {
  const present = aside.filter(Boolean);
  return el('li', { className: 'nx-people__item' }, [
    avatar({ name: knownName }),
    el('div', { className: 'nx-people__body' }, [
      el('p', { className: 'nx-people__name' }, [
        el('span', { text: name }),
        self && el('span', { className: 'badge nx-badge nx-badge--primary', text: 'Você' }),
      ]),
      details,
    ]),
    present.length > 0 && el('div', { className: 'nx-people__aside' }, present),
  ]);
}
