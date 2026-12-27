/**
 * Icons of the interface.
 *
 * One family only (Lucide, ISC license), drawn as inline SVG that inherits the text color, so an
 * icon always matches the label next to it. Emoji are never used as interface icons: they render
 * differently on each system and cannot follow the palette.
 *
 * Each caller imports the icons it uses by name (`import { LogOut } from 'lucide'`), so a page
 * ships only those drawings. The SVG is built node by node; no markup string is parsed.
 */
import { createElement } from 'lucide';

/**
 * Creates the SVG element of an icon.
 *
 * An icon next to a visible label is decoration and is hidden from assistive technology. An icon
 * that stands alone (an icon-only button names itself with `aria-label` on the button instead) or
 * carries meaning by itself must receive `label`.
 *
 * @param {import('lucide').IconNode} iconNode an icon exported by `lucide`
 * @param {object} [options]
 * @param {string} [options.label] accessible name; when absent the icon is decorative
 * @param {string} [options.className] additional classes, for instance `nx-icon--lg`
 * @returns {SVGElement} the icon, sized by the `nx-icon` class
 */
export function icon(iconNode, { label, className } = {}) {
  const svg = createElement(iconNode);
  svg.setAttribute('class', ['nx-icon', className].filter(Boolean).join(' '));
  svg.setAttribute('focusable', 'false');
  // Size comes from the stylesheet; the library's fixed 24 px would override the `em` sizing.
  svg.removeAttribute('width');
  svg.removeAttribute('height');
  if (label) {
    svg.setAttribute('role', 'img');
    svg.setAttribute('aria-label', label);
  } else {
    svg.setAttribute('aria-hidden', 'true');
  }
  return svg;
}
