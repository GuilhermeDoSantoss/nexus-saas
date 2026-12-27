/**
 * Avatar: who a row, a comment or the account menu refers to.
 *
 * The platform stores no photo, so the avatar is always generated: the initials of the display
 * name when there is one, a neutral person icon when there is not. It is decoration next to a
 * name that is already written, so it is hidden from assistive technology.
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
 * @param {string | null} [options.name] display name; inserted as text, so it may come from the API
 * @param {'sm' | 'md' | 'lg'} [options.size] visual size; defaults to `md`
 * @returns {HTMLElement} a decorative element (`aria-hidden`)
 */
export function avatar({ name = null, size = 'md' } = {}) {
  const letters = initials(name);
  const className = size === 'md' ? 'nx-avatar' : `nx-avatar nx-avatar--${size}`;
  return el(
    'span',
    { className, attrs: { 'aria-hidden': 'true' }, text: letters || undefined },
    letters ? [] : [icon(User)],
  );
}
