/**
 * Os campos de um formulário: um rótulo, o controle e o texto de ajuda, ligados entre si.
 *
 * Todo campo montado aqui segue as mesmas regras, e uma tela não pode esquecer nenhuma:
 *
 * - um `<label>` visível ligado ao controle por `for`/`id`; um placeholder nunca é o rótulo;
 * - o texto de ajuda é a descrição do controle (`aria-describedby`), lido junto com ele;
 * - `name` é o nome que a API usa para o campo, e é por ele que uma recusa que nomeia um campo o
 *   encontra (form.js);
 * - um grupo de opções é um `<fieldset>` nomeado pelo `<legend>` dele, e cada opção pode trazer a
 *   explicação do que escolhê-la significa.
 *
 * Os identificadores derivam de um prefixo que quem chama dá, único na página, e assim dois
 * formulários na tela nunca dividem um.
 */
import { el } from '../utils/dom.js';
import { icon } from './icon.js';

/**
 * Um campo de texto com rótulo e texto de ajuda.
 *
 * @param {object} options
 * @param {string} options.idPrefix o prefixo dos identificadores, único na página
 * @param {string} options.name o nome do campo, o que a API usa
 * @param {string} options.label o rótulo visível
 * @param {string} [options.help] o que digitar, mostrado abaixo do campo e lido junto com ele
 * @param {string} [options.type] o tipo do campo; por padrão, `text`
 * @param {Record<string, string | number | boolean>} [options.attrs] outros atributos do campo
 * @returns {{ group: HTMLElement, input: HTMLInputElement }} o bloco e o campo dele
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
 * Um campo com rótulo para um texto de várias linhas, com o texto de ajuda.
 *
 * Um `<textarea>`, então uma quebra de linha digitada pela pessoa é mantida. É opcional, a menos
 * que quem chama diga o contrário: o texto longo de um formulário (uma descrição) costuma ser.
 *
 * @param {object} options
 * @param {string} options.idPrefix o prefixo dos identificadores, único na página
 * @param {string} options.name o nome do campo, o que a API usa
 * @param {string} options.label o rótulo visível
 * @param {string} [options.help] o que digitar, mostrado abaixo do campo e lido junto com ele
 * @param {number} [options.rows] a altura do campo, em linhas; por padrão, 4
 * @param {Record<string, string | number | boolean>} [options.attrs] outros atributos do campo
 * @returns {{ group: HTMLElement, input: HTMLTextAreaElement }} o bloco e o campo dele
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
 * Uma lista com rótulo, da qual uma opção é escolhida.
 *
 * Um `<select>` nativo, para opções que são muitas ou que são dados (as pessoas de um projeto): o
 * teclado, a busca pelas primeiras letras e o seletor de um celular vêm com ele. Poucas opções
 * fixas com um significado a explicar ficam melhor em {@link choiceField}.
 *
 * @param {object} options
 * @param {string} options.idPrefix o prefixo dos identificadores, único na página
 * @param {string} options.name o nome do campo, o que a API usa
 * @param {string} options.label o rótulo visível
 * @param {string} [options.help] o que escolher, mostrado abaixo do campo e lido junto com ele
 * @param {Array<{ value: string, label: string }>} options.choices as opções, na ordem em que
 *   aparecem; um rótulo pode ser um dado e é inserido como texto
 * @param {string} [options.selected] o valor da opção que começa escolhida; por padrão, a primeira
 * @returns {{ group: HTMLElement, input: HTMLSelectElement }} o bloco e o campo dele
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
 * Uma opção de um `<select>`.
 *
 * @param {{ value: string, label: string }} choice o valor, e o texto por que ela é mostrada
 * @param {boolean} [selected] se é a escolhida
 * @returns {HTMLElement}
 */
export function selectOption({ value, label }, selected = false) {
  return el('option', { text: label, attrs: { value, selected } });
}

/**
 * Um grupo de opções que se excluem, cada uma com uma explicação, se for o caso.
 *
 * Botões de opção, e não um `<select>`: as opções são poucas, e o que cada uma significa está na
 * tela antes de a pessoa escolher, em vez de escondido atrás de uma lista.
 *
 * @param {object} options
 * @param {string} options.idPrefix o prefixo dos identificadores, único na página
 * @param {string} options.name o nome do campo, o que a API usa
 * @param {string} options.legend o que está sendo escolhido
 * @param {Array<{ value: string, label: string, description?: string,
 *   iconNode?: import('lucide').IconNode }>} options.choices as opções, na ordem em que aparecem;
 *   com um ícone, a opção é desenhada como um cartão
 * @param {string | null} [options.selected] o valor da opção que começa escolhida
 * @returns {{ group: HTMLFieldSetElement, inputs: HTMLInputElement[] }} o grupo e os botões de
 *   opção dele, na ordem de `choices`
 */
export function choiceField({ idPrefix, name, legend, choices, selected = null }) {
  const inputs = [];
  const options = choices.map(({ value, label, description, iconNode }) => {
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
    return el(
      'div',
      { className: iconNode ? 'nx-choice nx-choice--card' : 'form-check nx-choice' },
      [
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
        iconNode && el('span', { className: 'nx-choice__icon' }, [icon(iconNode)]),
      ],
    );
  });
  const group = /** @type {HTMLFieldSetElement} */ (
    el('fieldset', { className: 'nx-choice-group' }, [
      el('legend', { className: 'form-label', text: legend }),
      ...options,
    ])
  );
  return { group, inputs };
}
