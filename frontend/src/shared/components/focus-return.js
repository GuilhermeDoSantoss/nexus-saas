/**
 * Where the keyboard focus goes when a dialog closes.
 *
 * It returns to the control that opened the dialog, so the person continues from where they
 * were. That control is not always there: while the dialog was open, a read of the page may have
 * removed it, hidden it or disabled it (somebody archived the project whose "Arquivar" question
 * was on screen). The browser would then leave the focus on the document, and a keyboard or
 * screen reader user would start over from the top without being told.
 */

/**
 * Gives the focus back to the control that opened a dialog, or to the main content of the page
 * when that control can no longer take it.
 *
 * @param {Element | null} opener what had the focus when the dialog was opened
 * @returns {void}
 */
export function returnFocus(opener) {
  if (opener instanceof HTMLElement && opener.isConnected) {
    opener.focus();
  }
  // Asked of the document instead of assumed: a control that is in the page but hidden or
  // disabled accepts no focus, and the call above then does nothing.
  if (document.activeElement !== opener) {
    // Every page has its main content as a focus target (the skip link uses it too).
    document.querySelector('main')?.focus({ preventScroll: true });
  }
}
