/**
 * Keeps the keyboard out of the page behind a modal while the modal is still opening.
 *
 * Bootstrap traps the focus inside a modal only when its opening transition has ended (about
 * 450 ms: the backdrop, then the dialog). Until then the backdrop already keeps the mouse away
 * from the page, and nothing does the same for the keyboard: Tab walks the controls behind the
 * dialog, and Enter on one of them opens a second dialog over the first. Measured in Chromium on
 * the page of a project: Enter on "Adicionar participantes", Tab, Enter, and the question
 * "Sair do projeto?" was on screen over the first dialog. Two dialogs at once break the focus
 * trap of both, and the second one may be a destructive question nobody meant to ask.
 *
 * Holding Tab is enough, and nothing else is held. The dialogs a person opens (dialog.js,
 * confirm-dialog.js) take the focus away from the control that opened them, so during the opening
 * no control of the page has the focus, and Tab is the only key that can give it to one. The
 * notice of a session that ended (session-recovery.js) leaves the focus where it was, because it
 * returns there; a key on that control can only send a request that finds no session, and that
 * announces nothing new. Shortcuts of the browser and of assistive technology are left alone on
 * purpose.
 *
 * The hold ends when the modal is shown, which is when Bootstrap's own trap starts, and also when
 * the modal is gone, so a modal closed before it finished opening leaves no listener behind.
 */

/**
 * Holds Tab from now until the modal is on screen or gone.
 *
 * Must be called before `show()` of the modal, in the same task: a key pressed between the two
 * would otherwise go through.
 *
 * @param {HTMLElement} modal the element of a Bootstrap modal that is about to be shown
 * @returns {void}
 */
export function holdTabWhileOpening(modal) {
  /** @param {KeyboardEvent} event */
  const hold = (event) => {
    if (event.key === 'Tab') {
      event.preventDefault();
    }
  };
  const release = () => document.removeEventListener('keydown', hold, true);

  // Capture phase on the document: the hold cannot be undone by a handler of the page, and it
  // sees the key wherever the focus happens to be.
  document.addEventListener('keydown', hold, true);
  modal.addEventListener('shown.bs.modal', release, { once: true });
  modal.addEventListener('hidden.bs.modal', release, { once: true });
}
