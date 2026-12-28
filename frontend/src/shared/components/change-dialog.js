/**
 * The two ways a screen asks the API for a change, once for every screen: a button of an entry of
 * a list ({@link attempt}) and a form in a dialog ({@link openChangeDialog}).
 *
 * Neither decides what a failure means for the page. The lists of a page change each other, and a
 * refusal may be news about the whole page (the organization was suspended, the project is no
 * longer the person's), so both hand the outcome to the page that holds them
 * (organization-page-host.js).
 */
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { el } from '../utils/dom.js';
import { runWhileBusy } from './busy-button.js';
import { openDialog } from './dialog.js';
import { bindForm } from './form.js';

/** @typedef {import('./organization-page-host.js').OrganizationPageHost} OrganizationPageHost */

/**
 * Runs the request a button of a list starts and reports a failure only after the button was
 * released.
 *
 * The order matters for the keyboard. A busy button is disabled and loses the focus; it gets the
 * focus back when released (busy-button.js). Reporting a failure reads the lists again, which
 * removes the button: done while the button was still busy, the focus would be nowhere when the
 * list was redrawn and nothing could put it back. Done after the release, the list finds the
 * focus inside it and keeps it there (paged-list.js).
 *
 * @param {HTMLButtonElement} button the control that was activated
 * @param {() => Promise<unknown>} request the change to send
 * @param {(error: unknown) => void} onFailure called with what the request threw
 * @returns {Promise<boolean>} true when the request succeeded
 */
export async function attempt(button, request, onFailure) {
  /** @type {{ error: unknown } | null} */
  let failure = null;
  let succeeded = false;
  await runWhileBusy(button, async () => {
    try {
      await request();
      succeeded = true;
    } catch (error) {
      failure = { error };
    }
  });
  if (failure !== null) {
    onFailure(/** @type {{ error: unknown }} */ (failure).error);
  }
  return succeeded;
}

/** What the request of a form resolves to when the page took its refusal over. */
const PAGE_LEFT = Symbol('the page has nothing left to show');

/**
 * Opens the dialog of a change that is made through a form: a new role, a new invitation, a new
 * project.
 *
 * The rules are the same for every one of them:
 *
 * - While the request is in flight the dialog cannot be left: Escape, a click outside and the
 *   close button do nothing, and "Cancelar" is disabled. The change cannot be called back, and
 *   its answer is shown in this dialog and nowhere else. Closed meanwhile, the dialog would take
 *   the answer with it: the person would not learn whether the change was made, and something
 *   shown only here (the link of an invitation) would never be seen. The wait is bounded by the
 *   time limit of every request (http-client.js).
 * - A refusal releases the dialog. What was typed is kept, the reason is shown above the fields
 *   (form.js), and the person corrects it or cancels.
 * - The page is read again when the dialog closes after a request that may have changed
 *   something, or whose refusal is news about what is on screen: it succeeded, somebody else got
 *   there first, the role of whoever acts changed, or it ended without a verdict. This dialog
 *   never has the page read under itself: the redraw would remove the button that opened it, and
 *   the focus would have nowhere to return to. A session that ended changed nothing, and nothing
 *   can be read without one: that refusal marks nothing as stale.
 * - A refusal that ends what the page can show closes the dialog and writes nothing in it: the
 *   page has already drawn that state, and the same news twice, once in a dialog on its way out,
 *   is noise.
 * - After a success the dialog stays held until `onDone` decides what comes next: it closes the
 *   dialog, shows something else in it, or leaves the page.
 *
 * @template T
 * @param {object} options
 * @param {Pick<OrganizationPageHost, 'refresh' | 'leavesPage'>} options.page what the dialog
 *   asks of the page it was opened on
 * @param {string} options.title what the dialog is about; inserted as text
 * @param {Array<Node | null | false>} options.fields what the form shows above its two buttons
 * @param {string} options.submitLabel the words of the button that sends the change
 * @param {boolean} [options.pageIsStale] whether the page is already known to show something old:
 *   it is then read again when the dialog closes, whatever happens in it; defaults to false
 * @param {HTMLElement | null} [options.initialFocus] the control that receives the focus
 * @param {(values: FormData) => Promise<T>} options.send sends the change
 * @param {(answer: T, controls: { dialog: import('./dialog.js').OpenDialog, submit: HTMLButtonElement }) => void} options.onDone
 *   called with what `send` resolved, and with the dialog and its submit button
 * @param {Pick<Parameters<typeof bindForm>[1], 'validate' | 'fieldsByCode' | 'fieldMessages' | 'messages'>} [options.form]
 *   the checks and the texts of the form (form.js)
 * @returns {{ dialog: import('./dialog.js').OpenDialog, form: HTMLFormElement, submit: HTMLButtonElement }}
 *   the dialog, its form and its submit button, for a caller that changes them while the dialog
 *   is open
 */
export function openChangeDialog({
  page,
  title,
  fields,
  submitLabel,
  pageIsStale = false,
  initialFocus = null,
  send,
  onDone,
  form: formOptions = {},
}) {
  const submit = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-primary', text: submitLabel, attrs: { type: 'submit' } })
  );
  const cancel = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', text: 'Cancelar', attrs: { type: 'button' } })
  );
  const form = /** @type {HTMLFormElement} */ (
    el('form', { className: 'nx-stack', attrs: { novalidate: true } }, [
      ...fields,
      el('div', { className: 'nx-form-actions' }, [submit, cancel]),
    ])
  );
  const dialog = openDialog({ title, content: [form], initialFocus });
  cancel.addEventListener('click', () => dialog.close());

  let stale = pageIsStale;
  dialog.closed.then(() => {
    if (stale) {
      page.refresh();
    }
  });

  /** Holds the dialog while a request is in flight, and releases it. */
  const hold = (held) => {
    dialog.setDismissible(!held);
    cancel.disabled = held;
  };

  bindForm(form, {
    ...formOptions,
    async submit(values) {
      hold(true);
      try {
        return { answer: await send(values) };
      } catch (error) {
        const cancelled = isCancellation(error);
        if (!cancelled && page.leavesPage(error)) {
          dialog.close();
          return PAGE_LEFT;
        }
        hold(false);
        if (!cancelled && !isAnnouncedSessionLoss(error)) {
          stale = true;
        }
        throw error;
      }
    },
    onSuccess(outcome) {
      if (outcome === PAGE_LEFT) {
        return;
      }
      stale = true;
      onDone(/** @type {{ answer: T }} */ (outcome).answer, { dialog, submit });
    },
  });
  return { dialog, form, submit };
}
