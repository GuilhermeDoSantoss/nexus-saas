/**
 * The dialog in which a person edits something other people may be editing at the same time: a
 * project, a task.
 *
 * The API carries a version of each of them. An edition names the version the person saw, and is
 * refused with `412` when that is no longer the one in force. What happens then is the same for
 * every screen, and it is here:
 *
 * - Nothing is sent again by the page. The person reads what changed and decides.
 * - What they typed stays in the fields. A field they had not touched takes the current value,
 *   and a field both changed shows the current value next to what they wrote (version-merge.js).
 * - They may give up their text and take the current version, in one step.
 * - What changed outside the fields of the form is said too: somebody who corrects the title of a
 *   task has to know that it was cancelled meanwhile.
 * - Only what the person changed is sent, so a field left alone never overwrites what somebody
 *   else did to it.
 *
 * A form with nothing changed is not sent, and says so. Everything else about a change made in a
 * dialog (one submission at a time, the dialog held while the request runs, the refusals) is in
 * change-dialog.js.
 *
 * The caller says how its resource is read, saved and written in the fields. It keeps what is on
 * the page behind the dialog up to date with `onCurrent`.
 */
import { ApiError } from '../api/problem.js';
import { el, render } from '../utils/dom.js';
import { changedFields, mergeWithCurrent } from '../utils/version-merge.js';
import { openChangeDialog } from './change-dialog.js';

/**
 * A field of the form, and how its value is read, written and said.
 *
 * @typedef {object} EditField
 * @property {string} name the name the API uses for the field
 * @property {string} currentLabel how the field is called in the list of current values ("Nome
 *   atual")
 * @property {HTMLElement} group the label, the control and the help (fields.js)
 * @property {HTMLElement} input the control, for the focus
 * @property {() => unknown} read the value in the control, normalized as the API stores it
 * @property {(value: any) => void} show puts a value in the control
 * @property {(value: any) => string} describe the value written for a person, also when empty
 */

/**
 * Something that has a version: the resource as the API answered it and the tag of that version.
 *
 * @template R
 * @typedef {{ value: R, etag: string }} Versioned
 */

/**
 * Opens the edition of a resource.
 *
 * @template R
 * @param {object} options
 * @param {Pick<import('./organization-page-host.js').OrganizationPageHost, 'refresh' | 'leavesPage'>} options.page
 *   what the dialog asks of the page it was opened on
 * @param {string} options.title what the dialog is about
 * @param {string} options.subject the resource in a sentence ("este projeto", "esta tarefa")
 * @param {EditField[]} options.fields the fields, in the order shown
 * @param {Versioned<R>} options.opened the version the person starts from
 * @param {boolean} [options.pageIsStale] whether the page shows something older than that version
 *   (change-dialog.js); defaults to false
 * @param {(resource: R) => Record<string, unknown>} options.editableOf the values of the fields
 *   in a resource, normalized exactly as `read` of each field does: compared raw, a field nobody
 *   touched could look edited, and saving would overwrite somebody else's text with it
 * @param {(values: Record<string, unknown>) => Record<string, string>} options.validate checks
 *   made before sending: field name to message
 * @param {string} options.unchanged what to say when nothing was changed
 * @param {Pick<Parameters<typeof import('./form.js').bindForm>[1], 'fieldsByCode' | 'fieldMessages' | 'messages'>} options.form
 *   the texts of the refusals (form.js)
 * @param {() => Promise<Versioned<R>>} options.readCurrent reads the version in force
 * @param {(changes: Record<string, unknown>, etag: string) => Promise<Versioned<R>>} options.save
 *   sends the changes, made on the version of that tag
 * @param {(resource: R) => string | null} [options.closedNote] why the current version accepts no
 *   change anymore, or null when it does
 * @param {(before: R, now: R) => string | null} [options.otherChanges] what somebody else changed
 *   outside the fields of the form, or null
 * @param {(current: Versioned<R>) => void} [options.onCurrent] called with the version in force
 *   after a `412`, for the page behind the dialog
 * @param {(error: ApiError) => void} [options.onRefused] called with every other refusal
 * @param {(saved: Versioned<R>) => void} options.onSaved called with the resource as stored; the
 *   dialog closes by itself
 * @returns {import('./dialog.js').OpenDialog} the dialog, for a caller that has something to add
 *   to the form once it is open
 */
export function openEditDialog({
  page,
  title,
  subject,
  fields,
  opened,
  pageIsStale = false,
  editableOf,
  validate,
  unchanged,
  form,
  readCurrent,
  save,
  closedNote = () => null,
  otherChanges = () => null,
  onCurrent,
  onRefused,
  onSaved,
}) {
  const names = fields.map(({ name }) => name);
  /** The version this form works on; replaced when the API says there is a newer one. */
  let { value: resource, etag } = opened;
  let base = editableOf(resource);

  /** What is in the form now, as the API would store it. */
  const typed = () => Object.fromEntries(fields.map((field) => [field.name, field.read()]));
  const fill = (values) => fields.forEach((field) => field.show(values[field.name]));
  fill(base);

  // Where the current version is shown after a refusal; empty until then.
  const notice = el('div', { className: 'nx-version-notice', attrs: { hidden: true } });
  const say = (text) => el('p', { text });

  /** Puts the current version in the fields, by the person's choice, and says what was lost. */
  function useCurrentVersion() {
    fill(base);
    render(
      notice,
      say('Os campos agora mostram a versão atual. O que você tinha escrito foi descartado.'),
    );
    fields[0].input.focus();
  }

  /** The current value of each field both changed, and the way to give up what was typed. */
  function conflictList(merge) {
    const useCurrent = /** @type {HTMLButtonElement} */ (
      el('button', {
        className: 'btn btn-sm btn-secondary',
        text: 'Usar a versão atual',
        attrs: { type: 'button' },
      })
    );
    useCurrent.addEventListener('click', useCurrentVersion);
    return [
      say(
        'Outra pessoa alterou o mesmo que você. O que você escreveu continua nos campos, e a versão atual é esta:',
      ),
      el(
        'dl',
        { className: 'nx-detail-list' },
        merge.conflicts.map(({ field: name, theirs }) => {
          const field = /** @type {EditField} */ (fields.find((known) => known.name === name));
          return el('div', {}, [
            el('dt', { className: 'nx-detail-list__term', text: field.currentLabel }),
            // Data typed by somebody else: written as text.
            el('dd', {
              className: 'nx-detail-list__value nx-version-notice__value',
              text: field.describe(theirs),
            }),
          ]);
        }),
      ),
      merge.adopted.length > 0 &&
        say('Os campos em que você não tinha mexido agora mostram a versão atual.'),
      say('Salvar de novo substitui a versão atual pelo que você escreveu.'),
      useCurrent,
    ];
  }

  /**
   * What to tell the person about the version in force, by what became of the fields.
   *
   * @param {ReturnType<typeof mergeWithCurrent<Record<string, unknown>>>} merge what became of
   *   each field; `base` already holds the current values
   * @returns {Array<Node | false>}
   */
  function describeMerge(merge) {
    const closed = closedNote(resource);
    if (closed !== null) {
      return [say(`${closed} O que você escreveu continua nos campos, para copiar se precisar.`)];
    }
    if (merge.conflicts.length > 0) {
      return conflictList(merge);
    }
    if (Object.keys(changedFields({ fields: names, base, typed: merge.values })).length === 0) {
      // The version in force already has what was typed: saving again would send nothing. Nobody
      // is named, because it may be this person's own change, stored by a save whose answer never
      // arrived.
      return [
        say(
          'A versão atual já tem exatamente o que você escreveu. Não há nada a salvar: feche esta janela.',
        ),
      ];
    }
    if (merge.adopted.length > 0) {
      return [
        say(
          `Outra pessoa alterou ${subject}. Os campos em que você não tinha mexido agora mostram a versão atual: confira e salve de novo.`,
        ),
      ];
    }
    return [
      say(`Outra pessoa alterou ${subject}, sem mudar o que você editou. Confira e salve de novo.`),
    ];
  }

  /**
   * Brings the form, and the page behind it, up to the version in force after a `412`.
   *
   * Rejects with what the read threw when the current version cannot be read: the dialog then
   * reports that failure, and the next save meets the same `412` and comes back here.
   *
   * @param {Record<string, unknown>} values what the person had typed
   */
  async function adoptCurrentVersion(values) {
    const read = await readCurrent();
    const current = editableOf(read.value);
    const merge = mergeWithCurrent({ fields: names, base, typed: values, current });
    const other = otherChanges(resource, read.value);
    base = current;
    ({ value: resource, etag } = read);
    // The page behind the dialog moves to the same version, so nothing on screen is older than
    // what the dialog is about to compare against.
    onCurrent?.(read);
    fill(merge.values);
    render(notice, ...describeMerge(merge), other !== null && say(other));
    notice.hidden = false;
  }

  const { dialog: opening } = openChangeDialog({
    page,
    title,
    fields: [notice, ...fields.map(({ group }) => group)],
    submitLabel: 'Salvar alterações',
    pageIsStale,
    initialFocus: fields[0].input,
    form: {
      ...form,
      validate() {
        const values = typed();
        const problems = validate(values);
        const changes = changedFields({ fields: names, base, typed: values });
        // Named for no field on purpose: it is about the form as a whole.
        return Object.keys(problems).length === 0 && Object.keys(changes).length === 0
          ? { unchanged }
          : problems;
      },
    },
    async send() {
      const values = typed();
      // Only what the person changed: a field left alone cannot overwrite somebody's change.
      const changes = changedFields({ fields: names, base, typed: values });
      try {
        return await save(changes, etag);
      } catch (error) {
        if (error instanceof ApiError && error.status === 412) {
          await adoptCurrentVersion(values);
        } else if (error instanceof ApiError) {
          onRefused?.(error);
        }
        throw error;
      }
    },
    onDone(saved, { dialog }) {
      onSaved(saved);
      dialog.close();
    },
  });
  return opening;
}
