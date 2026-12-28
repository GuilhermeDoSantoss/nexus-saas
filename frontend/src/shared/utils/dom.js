/**
 * Safe DOM construction.
 *
 * Every value that reaches the page through this module is written as a text node or as an
 * attribute, never parsed as markup: a project name such as `<img onerror=...>` is shown as those
 * characters and executes nothing. That is why the code base has no `innerHTML`: building nodes
 * here is the only way a component puts data on screen (ADR-010).
 */

/**
 * Attributes this helper refuses to set. An event handler attribute (`onclick`) would be inline
 * script, which the content security policy blocks anyway; refusing it here makes the mistake
 * fail in a unit test instead of silently in the browser. `style` is refused for the same reason
 * (inline style) and `srcdoc` because it is parsed as a whole document.
 */
const FORBIDDEN_ATTRIBUTE = /^(on|style$|srcdoc$)/i;

/**
 * Creates an element.
 *
 * @param {string} tag element name, for instance `button`
 * @param {object} [options]
 * @param {string} [options.className] value of the `class` attribute
 * @param {string} [options.text] text content; inserted as text, so it may come from the API
 * @param {Record<string, string | number | boolean | null | undefined>} [options.attrs] attributes;
 *     `true` writes an empty attribute, while `false`, `null` and `undefined` skip it
 * @param {Array<Node | string | null | undefined | false>} [children] child nodes; strings become
 *     text nodes and empty values are skipped, so callers can write `condition && node`
 * @returns {HTMLElement} the new element, not yet attached to the document
 * @throws {TypeError} when `attrs` names an event handler, `style` or `srcdoc`
 */
export function el(tag, { className, text, attrs = {} } = {}, children = []) {
  const node = document.createElement(tag);
  if (className) {
    node.className = className;
  }
  for (const [name, value] of Object.entries(attrs)) {
    if (FORBIDDEN_ATTRIBUTE.test(name)) {
      throw new TypeError(`Attribute "${name}" cannot be set through el()`);
    }
    if (value === false || value === null || value === undefined) {
      continue;
    }
    node.setAttribute(name, value === true ? '' : String(value));
  }
  if (text !== undefined && text !== null) {
    node.textContent = String(text);
  }
  node.append(...present(children));
  return node;
}

/**
 * The children that are really there. `replaceChildren` and `append` write anything that is not a
 * node as text, so a `condition && node` left in would put the word "false" on the page.
 *
 * @param {Array<Node | string | null | undefined | false>} children
 * @returns {Array<Node | string>}
 */
function present(children) {
  return /** @type {Array<Node | string>} */ (
    children.filter((child) => child !== null && child !== undefined && child !== false)
  );
}

/**
 * Replaces everything inside `target` with `children`, in one operation, so the page never shows
 * the old and the new content together.
 *
 * @param {Element} target the container to refill
 * @param {...(Node | string | null | undefined | false)} children the new content; empty values are
 *     skipped, as in `el`
 * @returns {void}
 */
export function render(target, ...children) {
  target.replaceChildren(...present(children));
}
