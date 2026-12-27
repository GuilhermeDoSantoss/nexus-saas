/**
 * Avatar: who a row, a comment or the account menu refers to.
 *
 * The platform stores no photo, so the avatar is always generated: the initials of the display
 * name when there is one, a neutral person icon when there is not. It is decoration next to a
 * name that is already written, so it is hidden from assistive technology.
 *
 * The initials are drawn by the stylesheet from the `data-initials` attribute, not written as text
 * of the element. An avatar usually sits inside a control named after the person (the account
 * menu, later a row of the member list), and text inside a control is part of its visible label:
 * "BL Bruno Lima" would be a label that the accessible name "Menu da conta de Bruno Lima" does
 * not contain, which is what WCAG 2.5.3 (Label in Name) forbids, and a person using speech input
 * would be shown letters they cannot say to reach the control. Generated content is a picture of
 * the initials, as a photo would be, and leaves the label to the name written next to it.
 */
import { User } from 'lucide';
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * Initials of a display name: first letter of the first and of the last word.
 *
 * Works on user-supplied text of any alphabet (letters are taken by code point, so a name that
 * starts with an accented or non-Latin letter is not cut in half).
 *
 * @param {string | null | undefined} name display name as returned by the API
 * @returns {string} one or two letters, or an empty string when there is no usable name
 */
export function initials(name) {
  const words = (name ?? '').trim().split(/\s+/u).filter(Boolean);
  if (words.length === 0) {
    return '';
  }
  const first = Array.from(words[0])[0];
  const last = words.length > 1 ? Array.from(words[words.length - 1])[0] : '';
  return `${first}${last}`.toLocaleUpperCase('pt-BR');
}

/**
 * Creates an avatar.
 *
 * @param {object} [options]
 * @param {string | null} [options.name] display name, which may come from the API: only its
 *   initials are used, and they are set as an attribute value, never parsed as markup
 * @param {'sm' | 'md' | 'lg'} [options.size] visual size; defaults to `md`
 * @returns {HTMLElement} a decorative element (`aria-hidden`)
 */
export function avatar({ name = null, size = 'md' } = {}) {
  const letters = initials(name);
  const className = size === 'md' ? 'nx-avatar' : `nx-avatar nx-avatar--${size}`;
  return el(
    'span',
    // An attribute value is data, never markup: a hostile name stays text here as well.
    { className, attrs: { 'aria-hidden': 'true', 'data-initials': letters || null } },
    letters ? [] : [icon(User)],
  );
}
