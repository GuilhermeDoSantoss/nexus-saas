/**
 * Confirmation dialog: the pause before an action that cannot simply be undone (archive a project,
 * remove a member, revoke an invitation).
 *
 * - Modal: focus moves into the dialog, stays inside it while it is open (Bootstrap's focus trap)
 *   and returns to the control that opened it when it closes, so keyboard users never lose their
 *   place.
 * - Escape, the close button and a click outside all mean "cancel". The destructive action is
 *   never the default: focus starts on the cancel button.
 * - The control that opened it loses the focus at once, before the dialog is even on screen. The
 *   backdrop keeps a second click away from the page, and nothing does the same for the keyboard:
 *   a second Enter on a button that still had the focus would ask the same question a second
 *   time, over the first, and two dialogs at once break the focus trap of both. For the same
 *   reason Tab is held until the dialog is on screen (modal-opening.js): it would give the focus
 *   to another control of the page behind.
 * - The answer is "confirmed" only when the confirm button is what closed the dialog. A click on
 *   it while the dialog is still opening is ignored, as Bootstrap ignores it, and is never
 *   remembered: a person who then cancels has cancelled.
 * - Announced as a dialog named by its question and described by its consequence
 *   (`aria-labelledby`, `aria-describedby`). The role and `aria-modal` are not set here: Bootstrap
 *   writes `role="dialog"` and `aria-modal="true"` on every modal it shows, replacing whatever
 *   the markup had.
 * - The dialog only asks. It does not perform the action and knows nothing about permissions; the
 *   caller sends the request and handles a refusal from the backend.
 */
import Modal from 'bootstrap/js/src/modal.js';
import { el } from '../utils/dom.js';
import { returnFocus } from './focus-return.js';
import { holdTabWhileOpening } from './modal-opening.js';

let sequence = 0;

/**
 * Asks the person to confirm an action.
 *
 * @param {object} options
 * @param {string} options.title the question, naming the object ("Arquivar o projeto Atlas?")
 * @param {string} options.message consequence of confirming; inserted as text
 * @param {string} options.confirmLabel verb of the action ("Arquivar projeto"), never a bare "OK"
 * @param {string} [options.cancelLabel] label of the cancel button
 * @param {boolean} [options.destructive] true styles the confirmation as a destructive action
 * @returns {Promise<boolean>} resolves once the dialog is closed: true only when confirmed
 */
export function confirmAction({
  title,
  message,
  confirmLabel,
  cancelLabel = 'Cancelar',
  destructive = false,
}) {
  sequence += 1;
  const titleId = `nx-confirm-title-${sequence}`;
  const messageId = `nx-confirm-message-${sequence}`;
  const opener = document.activeElement;
  // Until the dialog takes the focus, no control of the page may hold it: a key pressed again
  // would activate the opener again.
  if (opener instanceof HTMLElement) {
    opener.blur();
  }

  const cancel = el('button', {
    className: 'btn btn-secondary',
    text: cancelLabel,
    attrs: { type: 'button', 'data-bs-dismiss': 'modal' },
  });
  const confirm = el('button', {
    className: destructive ? 'btn btn-danger' : 'btn btn-primary',
    text: confirmLabel,
    attrs: { type: 'button' },
  });
  const dialog = el(
    'div',
    {
      className: 'modal fade',
      attrs: {
        tabindex: '-1',
        'aria-labelledby': titleId,
        'aria-describedby': messageId,
      },
    },
    [
      el('div', { className: 'modal-dialog modal-dialog-centered' }, [
        el('div', { className: 'modal-content' }, [
          el('div', { className: 'modal-header' }, [
            el('h2', { className: 'modal-title', text: title, attrs: { id: titleId } }),
          ]),
          el('div', { className: 'modal-body' }, [
            el('p', { className: 'mb-0', text: message, attrs: { id: messageId } }),
          ]),
          el('div', { className: 'modal-footer' }, [cancel, confirm]),
        ]),
      ]),
    ],
  );
  document.body.append(dialog);

  return new Promise((resolve) => {
    let confirming = false;
    let confirmed = false;
    const modal = new Modal(dialog);
    // `hide()` does nothing while the opening transition runs, so the click alone proves nothing.
    // The choice is recorded by the closing itself: `hide.bs.modal` fires inside `hide()` when the
    // dialog really starts to close, and only then is a pending confirm click turned into the
    // answer. Every other way of closing finds `confirming` false and answers "cancelled".
    dialog.addEventListener('hide.bs.modal', () => {
      confirmed = confirming;
    });
    confirm.addEventListener('click', () => {
      confirming = true;
      modal.hide();
      confirming = false;
    });
    // The safe choice receives focus, so Enter right after opening cancels instead of destroying.
    dialog.addEventListener('shown.bs.modal', () => cancel.focus(), { once: true });
    dialog.addEventListener(
      'hidden.bs.modal',
      () => {
        modal.dispose();
        dialog.remove();
        returnFocus(opener);
        resolve(confirmed);
      },
      { once: true },
    );
    holdTabWhileOpening(dialog);
    modal.show();
  });
}
