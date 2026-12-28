/**
 * What the members list and the invitations list share: how a person is named, how a role and a
 * date are written, and what each list needs from the page that holds them.
 *
 * Both lists are parts of one page (members-page.js) and change each other: removing or demoting
 * a member revokes invitations. A list therefore never refreshes itself alone and never decides
 * what a failure means for the page; it tells the page, through {@link PeoplePage}.
 *
 * The two ways a change is asked for are here as well, once for both lists: a button of an entry,
 * confirmed first ({@link attempt}), and a form in a dialog ({@link openChangeDialog}).
 */
import { isAnnouncedSessionLoss } from '../../shared/api/problem.js';
import { runWhileBusy } from '../../shared/components/busy-button.js';
import { openDialog } from '../../shared/components/dialog.js';
import { bindForm } from '../../shared/components/form.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { dateElement } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { describeRole } from '../../shared/utils/roles.js';

/** @typedef {import('./members-api.js').Member} Member */

/**
 * What a list asks of the page.
 *
 * @typedef {object} PeoplePage
 * @property {() => void} refresh reads again the page of every list on screen, after a change;
 *   does nothing once the page showed that the organization cannot be shown
 * @property {(error: unknown, messages: Record<string, { title: string, message: string }>) => void} reportFailure
 *   tells the person about a change that failed and brings the lists up to date
 * @property {(error: unknown) => boolean} leavesPage whether a refusal, of a change or of a read,
 *   ended what the page can show (the organization was suspended, or is no longer the person's);
 *   when it did, the page has already drawn that state
 */

/**
 * What every list of the page is created with.
 *
 * @typedef {object} PeopleContext
 * @property {import('../../shared/api/session-api.js').Session} session the signed-in session
 * @property {import('../../shared/api/organizations-api.js').MyOrganization} organization the
 *   organization on screen, as the backend listed it for this person
 * @property {import('../../shared/api/organization-scope.js').OrganizationScope} scope the scope
 *   every request of the page goes through
 * @property {PeoplePage} page what the list asks of the page
 */

/** The role of whoever acts changed while the request ran: nothing was applied. */
export const ACTOR_CHANGED = {
  title: 'Seu papel mudou durante a ação',
  message:
    'Nada foi alterado. Atualize a página para ver o que o seu papel permite agora e tente de novo.',
};

/**
 * The name a member is shown by.
 *
 * The name comes from the person's last sign-in and may be absent; the end of the identifier then
 * tells two unnamed people apart. It is always absent for a member that was removed: the
 * application answers names only for whoever participates in the organization at that moment, so
 * the label says "removed" and does not suggest a person who never had a name.
 *
 * @param {Member} member
 * @returns {string}
 */
export function nameOf(member) {
  const name = typeof member.displayName === 'string' ? member.displayName.trim() : '';
  if (name) {
    return name;
  }
  const label = member.status === 'REVOKED' ? 'Pessoa removida' : 'Pessoa sem nome';
  const id = typeof member.identityId === 'string' ? member.identityId : '';
  return id ? `${label} (final ${id.slice(-4)})` : label;
}

/** A neutral badge with the label of a role. */
export function roleBadge(role) {
  return el('span', { className: 'badge nx-badge', text: describeRole(role).label });
}

/**
 * A line of secondary text made of parts separated by a middle dot; absent parts are left out.
 *
 * @param {Array<Node | string | null | false>} parts
 * @returns {HTMLElement}
 */
export function metaLine(parts) {
  const present = parts.filter((part) => part !== null && part !== false);
  const children = present.flatMap((part, index) =>
    index === 0 ? [part] : [el('span', { text: ' · ', attrs: { 'aria-hidden': 'true' } }), part],
  );
  return el('p', { className: 'nx-people__meta' }, children);
}

/**
 * A date with the words that say what it is ("Entrou em 12 de jan. de 2027"), or null.
 *
 * @param {string} prefix the words before the date
 * @param {unknown} instant an ISO 8601 instant, as the API sends it
 * @param {{ withTime?: boolean }} [options] `withTime` writes the hour too (dates.js)
 * @returns {HTMLElement | null}
 */
export function dated(prefix, instant, options) {
  const date = dateElement(instant, options);
  return date && el('span', {}, [`${prefix} `, date]);
}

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
const PAGE_LEFT = Symbol('the page left the organization');

/**
 * Opens the dialog of a change that is made through a form: a new role, a new invitation.
 *
 * Both lists have one, and the rules are the same for both:
 *
 * - While the request is in flight the dialog cannot be left: Escape, a click outside and the
 *   close button do nothing, and "Cancelar" is disabled. The change cannot be called back, and
 *   its answer is shown in this dialog and nowhere else. Closed meanwhile, the dialog would take
 *   the answer with it: the person would not learn whether the role changed, and an invitation
 *   would exist whose link, shown only here, nobody ever saw. The wait is bounded by the time
 *   limit of every request (http-client.js).
 * - A refusal releases the dialog. What was typed is kept, the reason is shown above the fields
 *   (form.js), and the person corrects it or cancels.
 * - The lists are read again when the dialog closes after a request that may have changed
 *   something, or whose refusal is news about them: it succeeded, the member was removed by
 *   somebody else, the role of whoever acts changed, or it ended without a verdict. This dialog
 *   never has them read under itself: the redraw would remove the button that opened it, and the
 *   focus would have nowhere to return to. A session that ended changed nothing, and nothing can
 *   be read without one: that refusal marks nothing as stale.
 * - A refusal that ends what the page can show (the organization was suspended, or is no longer
 *   the person's) closes the dialog and writes nothing in it: the page has already drawn that
 *   state, and the same news twice, once in a dialog on its way out, is noise.
 * - After a success the dialog stays held until `onDone` decides what comes next: it closes the
 *   dialog, shows something else in it, or leaves the page.
 *
 * @template T
 * @param {object} options
 * @param {PeoplePage} options.page what the dialog asks of the page
 * @param {string} options.title what the dialog is about; inserted as text
 * @param {Array<Node>} options.fields what the form shows above its two buttons
 * @param {string} options.submitLabel the words of the button that sends the change
 * @param {HTMLElement | null} [options.initialFocus] the control that receives the focus
 * @param {(values: FormData) => Promise<T>} options.send sends the change
 * @param {(answer: T, controls: { dialog: import('../../shared/components/dialog.js').OpenDialog, submit: HTMLButtonElement }) => void} options.onDone
 *   called with what `send` resolved, and with the dialog and its submit button
 * @param {Pick<Parameters<typeof bindForm>[1], 'validate' | 'fieldsByCode' | 'fieldMessages' | 'messages'>} [options.form]
 *   the checks and the texts of the form (form.js)
 * @returns {void}
 */
export function openChangeDialog({
  page,
  title,
  fields,
  submitLabel,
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

  let stale = false;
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
}
