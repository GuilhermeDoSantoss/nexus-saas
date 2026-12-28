/**
 * The fields of a form: a label, the control and the help text, tied together.
 *
 * Every field built here follows the same rules, so a screen cannot forget one:
 *
 * - a visible `<label>` bound to the control by `for`/`id`; a placeholder is never the label;
 * - the help text is the description of the control (`aria-describedby`), read with it;
 * - `name` is the name the API uses for the field, which is how a refusal that names a field
 *   finds it (form.js);
 * - a group of choices is a `<fieldset>` named by its `<legend>`, and each choice may carry the
 *   explanation of what choosing it means.
 *
 * The identifiers are derived from a prefix the caller gives, unique in the page, so two forms on
 * screen never share one.
 */
import { el } from '../utils/dom.js';

/**
 * A labelled text field with its help text.
 *
 * @param {object} options
 * @param {string} options.idPrefix prefix of the identifiers, unique in the page
 * @param {string} options.name name of the field, the one the API uses
 * @param {string} options.label visible label
 * @param {string} [options.help] what to type, shown under the field and read with it
 * @param {string} [options.type] type of the input; defaults to `text`
 * @param {Record<string, string | number | boolean>} [options.attrs] other attributes of the input
 * @returns {{ group: HTMLElement, input: HTMLInputElement }} the block and its input
 */
export function textField({ idPrefix, name, label, help, type = 'text', attrs = {} }) {
  const id = `${idPrefix}-${name}`;
  const input = /** @type {HTMLInputElement} */ (
    el('input', {
      className: 'form-control',
      attrs: {
        id,
        name,
        type,
        required: true,
        'aria-describedby': help ? `${id}-help` : null,
        ...attrs,
      },
    })
  );
  const group = el('div', {}, [
    el('label', { className: 'form-label', text: label, attrs: { for: id } }),
    input,
    help && el('div', { className: 'form-text', text: help, attrs: { id: `${id}-help` } }),
  ]);
  return { group, input };
}

/**
 * A labelled field for a text of several lines, with its help text.
 *
 * A `<textarea>`, so a line break typed by the person is kept. It is optional unless the caller
 * says otherwise: the long text of a form (a description) usually is.
 *
 * @param {object} options
 * @param {string} options.idPrefix prefix of the identifiers, unique in the page
 * @param {string} options.name name of the field, the one the API uses
 * @param {string} options.label visible label
 * @param {string} [options.help] what to type, shown under the field and read with it
 * @param {number} [options.rows] height of the field, in lines; defaults to 4
 * @param {Record<string, string | number | boolean>} [options.attrs] other attributes of the
 *   field
 * @returns {{ group: HTMLElement, input: HTMLTextAreaElement }} the block and its field
 */
export function textAreaField({ idPrefix, name, label, help, rows = 4, attrs = {} }) {
  const id = `${idPrefix}-${name}`;
  const input = /** @type {HTMLTextAreaElement} */ (
    el('textarea', {
      className: 'form-control',
      attrs: { id, name, rows, 'aria-describedby': help ? `${id}-help` : null, ...attrs },
    })
  );
  const group = el('div', {}, [
    el('label', { className: 'form-label', text: label, attrs: { for: id } }),
    input,
    help && el('div', { className: 'form-text', text: help, attrs: { id: `${id}-help` } }),
  ]);
  return { group, input };
}

/**
 * A labelled list of choices of which one is taken.
 *
 * A native `<select>`, for choices that are many or that are data (the people of a project): the
 * keyboard, the typing of the first letters and the picker of a phone come with it. A few fixed
 * choices with a meaning to explain belong in {@link choiceField}.
 *
 * @param {object} options
 * @param {string} options.idPrefix prefix of the identifiers, unique in the page
 * @param {string} options.name name of the field, the one the API uses
 * @param {string} options.label visible label
 * @param {string} [options.help] what to choose, shown under the field and read with it
 * @param {Array<{ value: string, label: string }>} options.choices the choices, in the order
 *   shown; a label may be data and is inserted as text
 * @param {string} [options.selected] value of the choice that starts selected; the first one by
 *   default
 * @returns {{ group: HTMLElement, input: HTMLSelectElement }} the block and its field
 */
export function selectField({ idPrefix, name, label, help, choices, selected }) {
  const id = `${idPrefix}-${name}`;
  const input = /** @type {HTMLSelectElement} */ (
    el(
      'select',
      {
        className: 'form-select',
        attrs: { id, name, 'aria-describedby': help ? `${id}-help` : null },
      },
      choices.map((choice) => selectOption(choice, choice.value === selected)),
    )
  );
  const group = el('div', {}, [
    el('label', { className: 'form-label', text: label, attrs: { for: id } }),
    input,
    help && el('div', { className: 'form-text', text: help, attrs: { id: `${id}-help` } }),
  ]);
  return { group, input };
}

/**
 * One choice of a `<select>`.
 *
 * @param {{ value: string, label: string }} choice its value, and what it is shown by
 * @param {boolean} [selected] whether it is the one taken
 * @returns {HTMLElement}
 */
export function selectOption({ value, label }, selected = false) {
  return el('option', { text: label, attrs: { value, selected } });
}

/**
 * A group of mutually exclusive choices, each with an optional explanation.
 *
 * Radio buttons and not a `<select>`: the choices are few, and what each one means is on screen
 * before the person chooses, instead of hidden behind a list.
 *
 * @param {object} options
 * @param {string} options.idPrefix prefix of the identifiers, unique in the page
 * @param {string} options.name name of the field, the one the API uses
 * @param {string} options.legend what is being chosen
 * @param {Array<{ value: string, label: string, description?: string }>} options.choices the
 *   choices, in the order shown
 * @param {string | null} [options.selected] value of the choice that starts selected
 * @returns {{ group: HTMLFieldSetElement, inputs: HTMLInputElement[] }} the group and its radio
 *   buttons, in the order of `choices`
 */
export function choiceField({ idPrefix, name, legend, choices, selected = null }) {
  const inputs = [];
  const options = choices.map(({ value, label, description }) => {
    const id = `${idPrefix}-${name}-${value.toLowerCase()}`;
    const input = /** @type {HTMLInputElement} */ (
      el('input', {
        className: 'form-check-input',
        attrs: {
          id,
          name,
          type: 'radio',
          value,
          checked: value === selected,
          'aria-describedby': description ? `${id}-description` : null,
        },
      })
    );
    inputs.push(input);
    return el('div', { className: 'form-check nx-choice' }, [
      input,
      el('label', {
        className: 'form-check-label nx-choice__label',
        text: label,
        attrs: { for: id },
      }),
      description &&
        el('div', {
          className: 'nx-choice__description',
          text: description,
          attrs: { id: `${id}-description` },
        }),
    ]);
  });
  const group = /** @type {HTMLFieldSetElement} */ (
    el('fieldset', { className: 'nx-choice-group' }, [
      el('legend', { className: 'form-label', text: legend }),
      ...options,
    ])
  );
  return { group, inputs };
}
