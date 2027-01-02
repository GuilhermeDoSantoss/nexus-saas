/**
 * Os dados de quem paga com cartão de débito, que o banco do cartão usa para confirmar a pessoa.
 *
 * São os que a autenticação do PagBank marca como obrigatórios (docs/adr/ADR-007, seção 10), e mais
 * nenhum: o complemento do endereço é opcional para ele, então não é pedido aqui.
 *
 * Eles saem desta página só para a biblioteca do provedor. O Nexus não os recebe: a compra que
 * chega ao backend leva o identificador da autenticação, e não o que foi digitado para obtê-la.
 * Nenhuma função deste módulo os guarda, e nenhuma mensagem os repete.
 */

/** As unidades da federação, pelo nome, na ordem em que são procuradas em uma lista. */
export const STATES = [
  ['AC', 'Acre'],
  ['AL', 'Alagoas'],
  ['AP', 'Amapá'],
  ['AM', 'Amazonas'],
  ['BA', 'Bahia'],
  ['CE', 'Ceará'],
  ['DF', 'Distrito Federal'],
  ['ES', 'Espírito Santo'],
  ['GO', 'Goiás'],
  ['MA', 'Maranhão'],
  ['MT', 'Mato Grosso'],
  ['MS', 'Mato Grosso do Sul'],
  ['MG', 'Minas Gerais'],
  ['PA', 'Pará'],
  ['PB', 'Paraíba'],
  ['PR', 'Paraná'],
  ['PE', 'Pernambuco'],
  ['PI', 'Piauí'],
  ['RJ', 'Rio de Janeiro'],
  ['RN', 'Rio Grande do Norte'],
  ['RS', 'Rio Grande do Sul'],
  ['RO', 'Rondônia'],
  ['RR', 'Roraima'],
  ['SC', 'Santa Catarina'],
  ['SP', 'São Paulo'],
  ['SE', 'Sergipe'],
  ['TO', 'Tocantins'],
];

const STATE_CODES = new Set(STATES.map(([code]) => code));

/** O maior endereço de e-mail que existe. */
export const LONGEST_EMAIL = 254;

/** Algo antes da arroba e um domínio com ponto depois dela. Se a caixa existe, só enviando. */
const EMAIL = /^[^\s@]+@[^\s@.]+(?:\.[^\s@.]+)+$/;

/** DDD, sem zero em nenhuma das posições, e os nove algarismos de um celular. */
const MOBILE_PHONE = /^[1-9][1-9]9[0-9]{8}$/;

const POSTAL_CODE = /^[0-9]{8}$/;

/** O código do Brasil na frente de um celular completo, como o navegador às vezes o preenche. */
const WITH_COUNTRY_CODE = /^55([0-9]{11})$/;

const digitsOf = (typed) => typed.replace(/[^0-9]/g, '');

const phoneOf = (typed) => digitsOf(typed).replace(WITH_COUNTRY_CODE, '$1');

/**
 * O nome como a autenticação o aceita: sem algarismos nem pontuação. O apóstrofo de um sobrenome
 * vira espaço, em vez de impedir a compra.
 */
const nameOf = (holder) => holder.replace(/[^\p{L}\p{M}]+/gu, ' ').trim();

/**
 * Os campos de quem paga, como estão na tela.
 *
 * @typedef {object} CardholderFields
 * @property {string} cardHolder o nome impresso no cartão, que é também o de quem paga
 * @property {string} payerEmail
 * @property {string} payerPhone
 * @property {string} billingPostalCode
 * @property {string} billingState
 * @property {string} billingCity
 * @property {string} billingStreet
 * @property {string} billingNumber
 */

/** Os nomes dos campos desta parte, na ordem da tela. O nome está entre os do cartão. */
export const CARDHOLDER_FIELDS = /** @type {const} */ ([
  'payerEmail',
  'payerPhone',
  'billingPostalCode',
  'billingState',
  'billingCity',
  'billingStreet',
  'billingNumber',
]);

/**
 * Quem paga, na forma que a autenticação recebe.
 *
 * @typedef {object} Cardholder
 * @property {string} name
 * @property {string} email
 * @property {{ area: string, number: string }} phone um celular do Brasil
 * @property {{ street: string, number: string, city: string, state: string, postalCode: string }}
 *   address o endereço de cobrança do cartão
 */

/**
 * O que precisa ser corrigido.
 *
 * @param {CardholderFields} fields
 * @returns {Partial<Record<keyof CardholderFields, string>>} nome do campo para mensagem, na ordem
 *   da tela; vazio quando está tudo certo
 */
export function cardholderProblems(fields) {
  /** @type {Partial<Record<keyof CardholderFields, string>>} */
  const problems = {};
  if (!nameOf(fields.cardHolder).includes(' ')) {
    problems.cardHolder = 'Escreva o nome e o sobrenome, como estão no cartão.';
  }
  const email = fields.payerEmail.trim();
  if (email.length > LONGEST_EMAIL || !EMAIL.test(email)) {
    problems.payerEmail = 'Informe um e-mail, como nome@exemplo.com.';
  }
  if (!MOBILE_PHONE.test(phoneOf(fields.payerPhone))) {
    problems.payerPhone = 'Informe um celular com DDD.';
  }
  if (!POSTAL_CODE.test(digitsOf(fields.billingPostalCode))) {
    problems.billingPostalCode = 'Informe o CEP, com 8 números.';
  }
  if (!STATE_CODES.has(fields.billingState)) {
    problems.billingState = 'Escolha o estado.';
  }
  if (fields.billingCity.trim() === '') {
    problems.billingCity = 'Informe a cidade.';
  }
  if (fields.billingStreet.trim() === '') {
    problems.billingStreet = 'Informe a rua ou a avenida.';
  }
  if (fields.billingNumber.trim() === '') {
    problems.billingNumber = 'Informe o número. Se não houver, escreva S/N.';
  }
  return problems;
}

/**
 * Quem paga, na forma que a autenticação recebe.
 *
 * @param {CardholderFields} fields campos já conferidos por {@link cardholderProblems}
 * @returns {Cardholder}
 */
export function readCardholder(fields) {
  const phone = phoneOf(fields.payerPhone);
  return {
    name: nameOf(fields.cardHolder),
    email: fields.payerEmail.trim(),
    phone: { area: phone.slice(0, 2), number: phone.slice(2) },
    address: {
      street: fields.billingStreet.trim(),
      number: fields.billingNumber.trim(),
      city: fields.billingCity.trim(),
      state: fields.billingState,
      postalCode: digitsOf(fields.billingPostalCode),
    },
  };
}

/**
 * O celular com o DDD entre parênteses e o hífen antes dos quatro últimos algarismos.
 *
 * Nenhum algarismo é descartado, para um número com o código do país poder ser terminado. E cada
 * sinal só aparece depois do algarismo que vem a seguir a ele: posto antes, apagar o traria de
 * volta, e a pessoa não conseguiria corrigir o que escreveu.
 *
 * @param {string} typed
 * @returns {string}
 */
export function formatPhone(typed) {
  const digits = phoneOf(typed);
  if (digits.length <= 2) {
    return digits;
  }
  const number = digits.slice(2);
  return `(${digits.slice(0, 2)}) ${
    number.length > 5 ? `${number.slice(0, 5)}-${number.slice(5)}` : number
  }`;
}

/**
 * O CEP com o hífen, que aparece só depois do sexto algarismo pela mesma razão.
 *
 * @param {string} typed
 * @returns {string}
 */
export function formatPostalCode(typed) {
  const digits = digitsOf(typed);
  return digits.length > 5 ? `${digits.slice(0, 5)}-${digits.slice(5)}` : digits;
}
