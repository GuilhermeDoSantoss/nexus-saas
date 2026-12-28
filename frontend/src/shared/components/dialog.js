/**
 * A dialog with content of the screen: a form, or a result the person has to act on before going
 * back to the page (the link of an invitation, shown once).
 *
 * `confirmAction` (confirm-dialog.js) asks a yes-or-no question and is the right tool for that.
 * This one is for everything else a screen puts in front of the page, and it keeps the rules a
 * dialog must follow in one place:
 *
 * - Modal: focus moves into the dialog, stays inside it while it is open (Bootstrap's focus trap)
 *   and returns to the control that opened it when it closes. When that control can no longer
 *   take it (the list it belonged to was redrawn meanwhile, or what it offered ended while the
 *   dialog was open and it is hidden or disabled), focus goes to the main content, so a keyboard
 *   user is never sent back to the top of the document.
 * - Named by its title (`aria-labelledby`). The role and `aria-modal` are written by Bootstrap on
 *   every modal it shows.
 * - Focus starts where the caller says, by default on the first field or button of the content;
 *   a dialog whose first control is destructive should name another one.
 * - The control that opened it loses the focus at once, before the dialog is even on screen. The
 *   backdrop keeps a second click away from the page, and nothing does the same for the keyboard:
 *   a second Enter on a button that still had the focus would open a second dialog over the
 *   first, and two dialogs at once break the focus trap of both (measured in Chromium: three key
 *   presses, three dialogs). For the same reason Tab is held until the dialog is on screen
 *   (modal-opening.js): it would give the focus to another control of the page behind.
 * - While it is dismissible, Escape, the close button and a click outside all close it. A dialog
 *   showing something the person would lose by closing it by accident is not dismissible: it has
 *   no close button, ignores Escape and the click outside, and is closed only by a control of
 *   its own content that calls `close()`. The same can be decided for a while (`setDismissible`):
 *   a form whose request is in flight holds its dialog until the answer, because the answer is
 *   shown in the dialog and the change cannot be called back.
 * - What it shows can be replaced while it is open (`replace`), so one flow stays in one dialog: a
 *   form and then its result, without a second dialog opening over the page. Whether it is
 *   dismissible is decided again on each replacement.
 * - A dialog that is closing takes no more input. It stays on screen for the moment its exit
 *   lasts, with its controls as they were: without this, a second click on the button that has
 *   just created something would create it again, and the creation of a task or of a project has
 *   no key that would tell the API it is the same one.
 * - The dialog removes itself from the document once closed, so nothing it showed (a form with an
 *   e-mail, a link with a token) stays in the page.
 *
 * The dialog holds no logic of the screen: the caller builds the content, wires its controls and
 * decides when to close.
 */
import Modal from 'bootstrap/js/src/modal.js';
import { el, render } from '../utils/dom.js';
import { returnFocus } from './focus-return.js';
import { holdTabWhileOpening } from './modal-opening.js';

let sequence = 0;

/** What may receive the initial focus when the caller names nothing. */
const FIRST_CONTROL =
  'input:not([type="hidden"]):not([disabled]), select:not([disabled]), textarea:not([disabled]), button:not([disabled])';

/**
 * @typedef {object} DialogView
 * @property {string} title what the dialog is about; inserted as text
 * @property {Array<Node | string | null | undefined | false>} content what the dialog shows,
 *   inside its body
 * @property {boolean} [dismissible] false for content that must not be closed by accident;
 *   defaults to true
 * @property {HTMLElement | null} [initialFocus] the control that receives focus once the content
 *   is on screen; by default the first field or button of the content
 */

/**
 * @typedef {object} OpenDialog
 * @property {HTMLElement} element the dialog itself, for a caller that needs to look inside
 * @property {(view: DialogView) => void} replace shows something else in the same dialog and
 *   moves focus to it
 * @property {(mayDismiss: boolean) => void} setDismissible says whether Escape, the close button
 *   and a click outside close the dialog from now on, without changing what it shows
 * @property {() => void} close closes the dialog whether it is dismissible or not; safe to call
 *   while it is still opening, and more than once
 * @property {Promise<void>} closed settles once the dialog is gone and focus is back on the page
 */

/**
 * Opens a dialog.
 *
 * @param {DialogView} view what the dialog shows first
 * @returns {OpenDialog}
 */
export function openDialog(view) {
  sequence += 1;
  const titleId = `nx-dialog-title-${sequence}`;
  const opener = document.activeElement;
  // Until the dialog takes the focus, no control of the page may hold it: a key pressed again
  // would activate the opener again.
  if (opener instanceof HTMLElement) {
    opener.blur();
  }

  const title = el('h2', { className: 'modal-title', attrs: { id: titleId } });
  const dismiss = /** @type {HTMLButtonElement} */ (
    el('button', {
      className: 'btn-close',
      attrs: { type: 'button', 'data-bs-dismiss': 'modal', 'aria-label': 'Fechar' },
    })
  );
  const body = el('div', { className: 'modal-body' });
  const element = el(
    'div',
    { className: 'modal fade', attrs: { tabindex: '-1', 'aria-labelledby': titleId } },
    [
      el('div', { className: 'modal-dialog modal-dialog-centered modal-dialog-scrollable' }, [
        el('div', { className: 'modal-content' }, [
          el('div', { className: 'modal-header' }, [title, dismiss]),
          body,
        ]),
      ]),
    ],
  );

  let dismissible = true;
  let shown = false;
  let closing = false;
  /** @type {HTMLElement | null} */
  let wantedFocus = null;

  /** Puts focus on what the caller named, or on the first control of the content. */
  function focusContent() {
    const target = wantedFocus ?? body.querySelector(FIRST_CONTROL);
    if (target instanceof HTMLElement) {
      target.focus();
    }
  }

  /** Decides whether Escape, the close button and a click outside close the dialog. */
  function setDismissible(mayDismiss) {
    dismissible = mayDismiss;
    // A hidden control cannot keep the focus: it goes to the dialog itself, never to the page.
    if (!mayDismiss && document.activeElement === dismiss) {
      element.focus();
    }
    dismiss.hidden = !mayDismiss;
  }

  /** Draws a view; focus follows only when the dialog is already on screen. */
  function show({ title: text, content, dismissible: mayDismiss = true, initialFocus = null }) {
    title.textContent = text;
    render(body, ...content);
    setDismissible(mayDismiss);
    wantedFocus = initialFocus;
    if (shown) {
      focusContent();
    }
  }

  show(view);
  document.body.append(element);

  // Bootstrap fixes "static or not" when the modal is created. It is created static, and the
  // dismissal is granted here, at the moment it is asked for: Escape and a click outside reach
  // `hidePrevented.bs.modal`, and cancelling that event also cancels the refusal animation.
  const modal = new Modal(element, { backdrop: 'static', keyboard: false });
  element.addEventListener('hidePrevented.bs.modal', (event) => {
    if (dismissible) {
      event.preventDefault();
      modal.hide();
    }
  });

  element.addEventListener(
    'shown.bs.modal',
    () => {
      shown = true;
      // A close asked for while the dialog was opening is carried out now: Bootstrap ignores
      // `hide()` during the opening transition.
      if (closing) {
        modal.hide();
        return;
      }
      focusContent();
    },
    { once: true },
  );

  /** Takes the dialog out of use: from here on it is only something on its way out. */
  function retire() {
    element.inert = true;
    // The browser takes the focus out of an inert element only when it next paints (measured in
    // Chromium), and an Enter pressed before that would still submit the form.
    const focused = document.activeElement;
    if (focused instanceof HTMLElement && element.contains(focused)) {
      focused.blur();
    }
  }
  // Whoever closes it: a control of the content, the close button, Escape or a click outside.
  element.addEventListener('hide.bs.modal', retire);

  const closed = new Promise((resolve) => {
    element.addEventListener(
      'hidden.bs.modal',
      () => {
        modal.dispose();
        element.remove();
        returnFocus(opener);
        resolve();
      },
      { once: true },
    );
  });

  holdTabWhileOpening(element);
  modal.show();

  return {
    element,
    replace: show,
    setDismissible,
    close() {
      closing = true;
      // Here too, because a dialog still opening only starts to close once it is on screen.
      retire();
      if (shown) {
        modal.hide();
      }
    },
    closed: /** @type {Promise<void>} */ (closed),
  };
}
