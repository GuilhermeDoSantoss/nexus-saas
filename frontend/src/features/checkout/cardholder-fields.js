/**
 * Os campos de quem paga com cartão de débito: contato e endereço de cobrança.
 *
 * Só existem junto com os do cartão (card-fields.js), e só quando o meio escolhido pede a
 * confirmação do banco. Com qualquer outro meio a tela nem os mostra: pedir um dado que ninguém
 * usa seria coletá-lo à toa.
 */
import { selectField, textField } from '../../shared/components/fields.js';
import { el } from '../../shared/utils/dom.js';
import { formatPhone, formatPostalCode, LONGEST_EMAIL, STATES } from './cardholder-data.js';
import { formatWhileTyping } from './formatted-input.js';

/** Um celular com o código do país e toda a pontuação: "+55 (11) 98765-4321". */
const LONGEST_PHONE = 19;

/**
 * Cria os campos, vazios.
 *
 * Os valores de `autocomplete` são os de um endereço de cobrança, para o navegador preencher o que
 * a pessoa já guardou nele.
 *
 * @returns {HTMLElement}
 */
export function createCardholderFields() {
  const field = (name, label, attrs, help) =>
    textField({ idPrefix: 'checkout', name, label, help, attrs });
  const email = textField({
    idPrefix: 'checkout',
    name: 'payerEmail',
    label: 'E-mail',
    type: 'email',
    attrs: { autocomplete: 'email', maxlength: LONGEST_EMAIL, spellcheck: 'false' },
  });
  const phone = textField({
    idPrefix: 'checkout',
    name: 'payerPhone',
    label: 'Celular',
    type: 'tel',
    help: 'Com DDD.',
    attrs: { autocomplete: 'tel', maxlength: LONGEST_PHONE },
  });
  const postalCode = field('billingPostalCode', 'CEP', {
    autocomplete: 'billing postal-code',
    inputmode: 'numeric',
    maxlength: 9,
  });
  const state = selectField({
    idPrefix: 'checkout',
    name: 'billingState',
    label: 'Estado',
    choices: [
      { value: '', label: 'Escolha' },
      ...STATES.map(([value, label]) => ({ value, label })),
    ],
  });
  state.input.setAttribute('autocomplete', 'billing address-level1');
  const city = field('billingCity', 'Cidade', {
    autocomplete: 'billing address-level2',
    maxlength: 60,
  });
  const street = field('billingStreet', 'Rua ou avenida', {
    autocomplete: 'billing address-line1',
    maxlength: 160,
  });
  const number = field('billingNumber', 'Número', { autocomplete: 'off', maxlength: 20 });
  formatWhileTyping(phone.input, formatPhone);
  formatWhileTyping(postalCode.input, formatPostalCode);

  return el('fieldset', { className: 'nx-card-fields' }, [
    el('legend', { className: 'form-label', text: 'Dados para o banco confirmar a compra' }),
    el('p', {
      className: 'form-text mt-0 mb-0',
      text: 'O banco do cartão os usa para saber que é você. Vão direto ao PagBank: o Nexus não os recebe nem os guarda.',
    }),
    el('div', { className: 'nx-card-fields__pair' }, [email.group, phone.group]),
    el('div', { className: 'nx-card-fields__pair' }, [postalCode.group, state.group]),
    city.group,
    el('div', { className: 'nx-card-fields__pair' }, [street.group, number.group]),
  ]);
}
