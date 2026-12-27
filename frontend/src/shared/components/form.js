/**
 * Behaviour of a form that sends a change to the API.
 *
 * A screen declares its fields in HTML and says what submitting means; everything a form must get
 * right is here, once:
 *
 * - One submission at a time. A second Enter or a second click while the request is in flight is
 *   ignored, and the submit button shows it is working. This is what keeps a double click from
 *   creating two projects; where the API offers an idempotency key, the screen sends one as well.
 * - The button is released when the request settles, whatever the outcome, so a failure never
 *   leaves the form locked.
 * - A refusal that names fields marks those fields: `aria-invalid`, a message tied to the field by
 *   `aria-describedby`, and focus on the first of them, so the error is read where it must be
 *   fixed. A refusal about the form as a whole is shown above the fields and announced
 *   (`role="alert"`). So is a refusal that names something this form has no field for: the
 *   screen's own validation shows its message there, and a refusal of the API shows the general
 *   description, because its per-field texts ("fill in this field") mean nothing away from the
 *   field. Either way the person is told; a message nobody sees is the same as no message.
 * - What the person typed is never cleared by a failure. Only the screen decides, on success,
 *   whether to reset the form.
 * - The messages are the interface's (error-messages.js). The text the API wrote and the value it
 *   refused are never shown.
 * - A session that ended is not reported here when the page as a whole reacts to it
 *   (session-recovery.js): the form keeps its content for the person to submit again. On a page
 *   that does not watch the session, the form says it, because nobody else will.
 *
 * Expected markup: a `<form novalidate>` whose fields have a `name` equal to the name the API
 * uses for them, and a submit button. The message of a field is created after it, inside the
 * field's parent, and the message of the form at its top; no placeholder is needed in the HTML.
 *
 * Validation here is a courtesy, never a control: the backend validates again and is the only
 * authority.
 */
import { CircleAlert } from 'lucide';
import { describeError, describeFieldErrors } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { el } from '../utils/dom.js';
import { setButtonBusy } from './busy-button.js';
import { icon } from './icon.js';

let sequence = 0;

/**
 * Wires a form.
 *
 * @param {HTMLFormElement} form the form, with `novalidate`
 * @param {object} options
 * @param {(values: FormData) => Promise<unknown>} options.submit sends the change; receives the
 *   fields as they are at the moment of submission
 * @param {(result: unknown) => void} [options.onSuccess] called with what `submit` resolved
 * @param {(values: FormData) => Record<string, string>} [options.validate] checks made before
 *   sending, for an immediate answer: field name to message, empty when all is well. A name that
 *   is not a field of this form has its message shown above the fields
 * @param {Record<string, { field: string, message: string }>} [options.fieldsByCode] for the
 *   error codes that are about one field: which field, and what to tell the person
 * @param {Record<string, string>} [options.fieldMessages] the screen's text for a field refused
 *   by the API's validation, replacing the generic text of the rule
 * @param {Record<string, { title: string, message: string }>} [options.messages] the screen's
 *   texts for errors about the form as a whole, by code
 * @param {boolean} [options.safeToRepeat] true when `submit` sends an idempotency key that stays
 *   the same while the content does (idempotency.js): a submission that ended without a verdict is
 *   then described as safe to send again, instead of asking the person to check first
 * @returns {{ clearErrors: () => void }} `clearErrors` removes every message, for a screen that
 *   reuses the form (a dialog opened again)
 */
export function bindForm(
  form,
  { submit, onSuccess, validate, fieldsByCode, fieldMessages, messages, safeToRepeat = false },
) {
  sequence += 1;
  const formId = sequence;
  let submitting = false;
  /** @type {HTMLElement | null} */
  let formError = null;

  /** The control of a field, or null when the form has none by that name. */
  function control(name) {
    const found = form.elements.namedItem(name);
    // A group of radio buttons answers as a list: its first button stands for the group.
    const first = found instanceof RadioNodeList ? found[0] : found;
    return first instanceof HTMLElement ? first : null;
  }

  /** Identifier of the element that holds the message of a field. */
  const feedbackIdOf = (field) => `nx-form-${formId}-${field.getAttribute('name')}-error`;

  /** Marks a field as invalid and ties the message to it. */
  function showFieldError(field, message) {
    const feedbackId = feedbackIdOf(field);
    let feedback = document.getElementById(feedbackId);
    if (!feedback) {
      feedback = el('div', { className: 'invalid-feedback', attrs: { id: feedbackId } });
      // A screen reader reads the message when focus arrives at the field, as its description. A
      // field that already has the focus (Enter was pressed in it) is not read again, so there the
      // message has to announce itself.
      if (document.activeElement === field) {
        feedback.setAttribute('role', 'alert');
      }
      field.parentElement?.append(feedback);
    }
    // Written as text: the message is the interface's, and stays text even if that changes.
    feedback.textContent = message;
    field.classList.add('is-invalid');
    field.setAttribute('aria-invalid', 'true');
    const described = (field.getAttribute('aria-describedby') ?? '').split(/\s+/).filter(Boolean);
    if (!described.includes(feedbackId)) {
      field.setAttribute('aria-describedby', [...described, feedbackId].join(' '));
    }
  }

  /** Removes the message of a field, keeping the help text it was already described by. */
  function clearFieldError(field) {
    if (!field.classList.contains('is-invalid')) {
      return;
    }
    const feedbackId = feedbackIdOf(field);
    document.getElementById(feedbackId)?.remove();
    field.classList.remove('is-invalid');
    field.removeAttribute('aria-invalid');
    const described = (field.getAttribute('aria-describedby') ?? '')
      .split(/\s+/)
      .filter((id) => id && id !== feedbackId);
    if (described.length > 0) {
      field.setAttribute('aria-describedby', described.join(' '));
    } else {
      field.removeAttribute('aria-describedby');
    }
  }

  function clearErrors() {
    for (const field of form.querySelectorAll('.is-invalid')) {
      clearFieldError(/** @type {HTMLElement} */ (field));
    }
    formError?.remove();
    formError = null;
  }

  /**
   * Shows a message about the form as a whole, above the fields, and moves focus to it.
   *
   * @param {{ title: string, message: string, supportCode?: string | null }} description
   */
  function showFormError(description) {
    formError?.remove();
    formError = el(
      'div',
      { className: 'alert alert-danger nx-alert', attrs: { role: 'alert', tabindex: '-1' } },
      [
        icon(CircleAlert, { className: 'nx-alert__icon' }),
        el('div', { className: 'nx-alert__content' }, [
          // Styled as the title of the alert without being a heading: an error inside a form is
          // not a section of the page.
          el('p', { className: 'alert-heading', text: description.title }),
          el('p', { text: description.message }),
          description.supportCode &&
            el('p', { className: 'small' }, [
              'Código de suporte: ',
              el('span', { className: 'nx-code', text: description.supportCode }),
            ]),
        ]),
      ],
    );
    form.prepend(formError);
    formError.focus();
  }

  /**
   * Marks the given fields and focuses the first one.
   *
   * @param {Map<string, string> | Array<[string, string]>} entries field name to message
   * @returns {string[]} the messages of the names that are not fields of this form: the caller
   *   must say something above the fields instead, because a message nobody sees is the same as
   *   no message
   */
  function showFieldErrors(entries) {
    let first = null;
    const unplaced = [];
    for (const [name, message] of entries) {
      const field = control(name);
      if (!field) {
        unplaced.push(message);
        continue;
      }
      showFieldError(field, message);
      first ??= field;
    }
    first?.focus();
    return unplaced;
  }

  /** Shows a failed submission where the person can act on it. */
  function report(error) {
    // Cancelled, or a session that ended and that the page is already announcing: not this
    // form's to report.
    if (isCancellation(error) || isAnnouncedSessionLoss(error)) {
      return;
    }
    const fields = describeFieldErrors(error, { fieldsByCode, fieldMessages });
    if (fields.size === 0 || showFieldErrors(fields).length > 0) {
      showFormError(describeError(error, { messages, safeToRepeat }));
    }
  }

  // A field being corrected stops being shown as wrong; the backend judges it again on submit.
  form.addEventListener('input', (event) => {
    const name = event.target instanceof Element ? event.target.getAttribute('name') : null;
    const field = name ? control(name) : null;
    if (field) {
      clearFieldError(field);
    }
  });

  form.addEventListener('submit', async (event) => {
    event.preventDefault();
    if (submitting) {
      return;
    }
    clearErrors();
    const values = new FormData(form);
    const problems = Object.entries(validate?.(values) ?? {});
    if (problems.length > 0) {
      const unplaced = showFieldErrors(problems);
      if (unplaced.length > 0) {
        showFormError({ title: 'Revise os dados informados', message: unplaced.join(' ') });
      }
      return;
    }

    // The button that was used, or the form's default one after Enter in a field. `elements`
    // also lists a button placed outside the form and tied to it by `form=`, as dialogs do.
    const button =
      event.submitter instanceof HTMLButtonElement
        ? event.submitter
        : /** @type {HTMLButtonElement | undefined} */ (
            Array.from(form.elements).find(
              (control) => control instanceof HTMLButtonElement && control.type === 'submit',
            )
          );
    submitting = true;
    if (button) {
      setButtonBusy(button, true);
    }
    let result;
    try {
      result = await submit(values);
    } catch (error) {
      report(error);
      return;
    } finally {
      submitting = false;
      if (button) {
        setButtonBusy(button, false);
      }
    }
    onSuccess?.(result);
  });

  return { clearErrors };
}
