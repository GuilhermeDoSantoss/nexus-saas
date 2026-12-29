/**
 * Names typed by people: of an organization, of a project, the title of a task.
 *
 * The backend stores all of them the same way (composed characters, one space between words, none
 * around) and counts their length after that. The form does it too, so that a name that only
 * differs by spaces is not sent as a change, and one the backend would accept is not refused here
 * for how it was typed. The backend normalizes and validates again and is the only authority.
 */

/**
 * A name as the API stores it.
 *
 * @param {unknown} value what the field holds
 * @returns {string} empty when there is nothing but white space
 */
export function normalizeName(value) {
  return String(value ?? '')
    .normalize('NFC')
    .replace(/\s+/gu, ' ')
    .trim();
}

/**
 * The length of a name as the API counts it: in characters as a person sees them (code points),
 * and not in the units a string is stored in.
 *
 * @param {string} name the name, already normalized
 * @returns {number}
 */
export function nameLength(name) {
  return Array.from(name).length;
}
