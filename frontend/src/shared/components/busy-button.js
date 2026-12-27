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
 * Marks a button as busy or idle.
 *
 * `aria-busy` tells assistive technology that the control is working; `disabled` is what actually
 * blocks the second activation; the class draws the spinner over the label, which keeps its place
 * so the button does not change width.
 *
 * @param {HTMLButtonElement} button the button that started the action
 * @param {boolean} busy true while the request is in flight
 * @returns {void}
 */
export function setButtonBusy(button, busy) {
  button.disabled = busy;
  button.classList.toggle('nx-btn--loading', busy);
  if (busy) {
    button.setAttribute('aria-busy', 'true');
  } else {
    button.removeAttribute('aria-busy');
  }
}
