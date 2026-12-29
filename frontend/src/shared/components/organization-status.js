/**
 * The badge with the situation of an organization, written the same way wherever its data are.
 *
 * Always a word, and the color only reinforces it. A status added to the backend before the
 * interface learned its name is said to be unknown, never shown as its code.
 */
import { el } from '../utils/dom.js';

const STATUSES = {
  ACTIVE: { label: 'Ativa', className: 'nx-badge--success' },
  SUSPENDED: { label: 'Suspensa', className: 'nx-badge--warning' },
};

/** What is shown for a status without a name here: the neutral badge. */
const UNKNOWN_STATUS = { label: 'Não informada', className: '' };

/**
 * Creates the badge.
 *
 * @param {unknown} code the status as the API names it; never assumed to be active
 * @returns {HTMLElement}
 */
export function organizationStatusBadge(code) {
  const { label, className } =
    typeof code === 'string' && Object.hasOwn(STATUSES, code)
      ? STATUSES[/** @type {keyof typeof STATUSES} */ (code)]
      : UNKNOWN_STATUS;
  return el('span', { className: `badge nx-badge ${className}`.trim() }, [
    el('span', { className: 'nx-badge__dot', attrs: { 'aria-hidden': 'true' } }),
    label,
  ]);
}
