/**
 * Busy state of a button whose action is a request in flight.
 *
 * Prevents the double submission: while busy the button is disabled, so a second click or a second
 * Enter cannot send the same change twice. Callers set it before the request and clear it when
 * the request settles, so a failed request never leaves the button locked. A caller that leaves
 * the page on success (the sign-out) clears it only on failure: the button stays busy until the
 * browser is gone.
 */

/**
 * Buttons that had the focus when they became busy.
 *
 * A browser takes the focus away from a control that becomes disabled and leaves it on the
 * document, without an event (measured in Chromium). For somebody using the keyboard that is
 * losing their place: the next Tab starts at the top of the page.
 *
 * @type {WeakSet<HTMLButtonElement>}
 */
const focusedWhenBusy = new WeakSet();

/**
 * Marks a button as busy or idle.
 *
 * `aria-busy` tells assistive technology that the control is working; `disabled` is what actually
 * blocks the second activation; the class draws the spinner over the label, which keeps its place
 * so the button does not change width.
 *
 * A button that had the focus gets it back when it is released, unless the focus went somewhere
 * else meanwhile: a person who moved on, or a component that took it on purpose (the first field
 * with an error, a dialog), keeps it there.
 *
 * @param {HTMLButtonElement} button the button that started the action
 * @param {boolean} busy true while the request is in flight
 * @returns {void}
 */
export function setButtonBusy(button, busy) {
  if (busy && document.activeElement === button) {
    focusedWhenBusy.add(button);
  }
  button.disabled = busy;
  button.classList.toggle('nx-btn--loading', busy);
  if (busy) {
    button.setAttribute('aria-busy', 'true');
    return;
  }
  button.removeAttribute('aria-busy');
  const focused = document.activeElement;
  if (focusedWhenBusy.delete(button) && (focused === null || focused === document.body)) {
    button.focus();
  }
}

/**
 * Keeps a button whose action is done from being used again until what it belongs to is redrawn.
 *
 * A button of an entry of a list outlives its action: the entry stays on screen, as it was, until
 * the list is read again. Used once more in that moment, it would ask for what was just done.
 *
 * It looks busy and is not disabled, on purpose. The person keeps the focus on it, so the list
 * that redraws it finds the focus inside and keeps it there (paged-list.js); a disabled button
 * would have lost it. The activation is ignored by whoever checks `aria-busy`, as runWhileBusy
 * does.
 *
 * @param {HTMLButtonElement} button the button whose action succeeded
 * @param {Promise<unknown>} redrawn settles when the entry was drawn again, or could not be
 * @returns {Promise<void>}
 */
export async function holdUntilRedrawn(button, redrawn) {
  button.setAttribute('aria-busy', 'true');
  button.classList.add('nx-btn--loading');
  try {
    await redrawn;
  } finally {
    button.removeAttribute('aria-busy');
    button.classList.remove('nx-btn--loading');
  }
}

/**
 * Runs the action of a button once, however many times the button is activated meanwhile.
 *
 * The button is busy from the activation until the action settles and is released in every
 * outcome. An activation that arrives while the action runs does nothing: the check is on the
 * button's own state, so it also holds for a second event dispatched before the browser painted
 * the disabled state. For a form, use bindForm (form.js), which applies the same rule to Enter.
 *
 * @template T
 * @param {HTMLButtonElement} button the button that was activated
 * @param {() => Promise<T>} action the request, or whatever the button starts
 * @returns {Promise<T | undefined>} what the action resolved, or undefined for an activation that
 *   was ignored because the action was already running
 */
export async function runWhileBusy(button, action) {
  if (button.getAttribute('aria-busy') === 'true') {
    return undefined;
  }
  setButtonBusy(button, true);
  try {
    return await action();
  } finally {
    setButtonBusy(button, false);
  }
}
