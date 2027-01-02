/**
 * Os dados de um cartão, como a pessoa os digita e como a biblioteca do provedor os recebe.
 *
 * A página confere a forma antes de cifrar, para dizer no campo certo o que está errado: depois de
 * cifrado, ninguém além do provedor consegue ler o cartão, e a recusa dele não diz qual campo foi.
 *
 * O cartão em claro existe só aqui e nos campos da tela. Nenhuma função deste módulo o guarda, e
 * nenhuma mensagem repete o que foi digitado. Quem o envia é card-library.js, já cifrado.
 */

/** O maior nome que o provedor aceita para o portador. */
export const LONGEST_HOLDER = 30;

/** Quantos anos à frente a validade de um cartão pode estar: passou disso, é erro de digitação. */
const FARTHEST_EXPIRY_YEARS = 20;

const CARD_NUMBER = /^[0-9]{13,19}$/;
const SECURITY_CODE = /^[0-9]{3,4}$/;

/** Mês com dois algarismos e ano com dois ou quatro, que é como o navegador o preenche sozinho. */
const EXPIRY = /^(0[1-9]|1[0-2])\s*\/\s*([0-9]{4}|[0-9]{2})$/;

/** Letras de qualquer idioma, com acento, e o que separa as partes de um nome, até de empresa. */
const HOLDER = /^\p{L}[\p{L}\p{M}'& .-]*$/u;

/** Os espaços e hífens com que se separam os grupos de um número de cartão. */
const NUMBER_SEPARATORS = /[\s-]/g;

/**
 * Os campos do cartão, como estão na tela.
 *
 * @typedef {object} CardFields
 * @property {string} cardNumber
 * @property {string} cardExpiry mês e ano, "12/30"
 * @property {string} cardSecurityCode
 * @property {string} cardHolder o nome impresso no cartão
 */

/**
 * O cartão na forma que a biblioteca do provedor recebe.
 *
 * @typedef {object} Card
 * @property {string} number
 * @property {string} expMonth dois algarismos
 * @property {string} expYear quatro algarismos
 * @property {string} securityCode
 * @property {string} holder
 */

/** O dígito que fecha a conta de um número de cartão (algoritmo de Luhn). */
function passesLuhn(number) {
  let sum = 0;
  for (let index = 0; index < number.length; index += 1) {
    let digit = Number(number[number.length - 1 - index]);
    if (index % 2 === 1) {
      digit *= 2;
      if (digit > 9) {
        digit -= 9;
      }
    }
    sum += digit;
  }
  return sum % 10 === 0;
}

const numberOf = (typed) => typed.replace(NUMBER_SEPARATORS, '');

/** O nome como o backend e o provedor o esperam, com o apóstrofo do teclado do celular trocado. */
const holderOf = (typed) => typed.trim().replace(/[‘’]/g, "'");

/**
 * O mês e o ano da validade, ou null quando não são uma data de cartão. Um ano com dois algarismos
 * é deste século.
 */
function expiryOf(typed) {
  const [, month, year] = EXPIRY.exec(typed.trim()) ?? [];
  return month === undefined
    ? null
    : { month: Number(month), year: Number(year.length === 2 ? `20${year}` : year) };
}

/** Se um cartão com esta validade ainda serve: ele vale até o fim do mês impresso. */
function isInForce({ month, year }, now) {
  const months = year * 12 + month - (now.getFullYear() * 12 + now.getMonth() + 1);
  return months >= 0 && months <= FARTHEST_EXPIRY_YEARS * 12;
}

/**
 * O que precisa ser corrigido nos campos do cartão.
 *
 * @param {CardFields} fields
 * @param {Date} [now] o momento da conferência; o atual por padrão
 * @returns {Partial<Record<keyof CardFields, string>>} nome do campo para mensagem, na ordem da
 *   tela; vazio quando está tudo certo
 */
export function cardProblems(fields, now = new Date()) {
  /** @type {Partial<Record<keyof CardFields, string>>} */
  const problems = {};
  const number = numberOf(fields.cardNumber);
  // Um número só de zeros fecha a conta do dígito e não é de cartão nenhum.
  if (!CARD_NUMBER.test(number) || Number(number) === 0 || !passesLuhn(number)) {
    problems.cardNumber = 'Confira o número: ele não é o de um cartão.';
  }
  const expiry = expiryOf(fields.cardExpiry);
  if (expiry === null) {
    problems.cardExpiry = 'Informe o mês e o ano da validade, como 12/30.';
  } else if (!isInForce(expiry, now)) {
    problems.cardExpiry = 'Confira a validade: um cartão vencido não pode ser usado.';
  }
  if (!SECURITY_CODE.test(fields.cardSecurityCode)) {
    problems.cardSecurityCode = 'Informe os 3 ou 4 números do código de segurança.';
  }
  const holder = holderOf(fields.cardHolder);
  if (holder.length > LONGEST_HOLDER || !HOLDER.test(holder)) {
    problems.cardHolder = `Escreva o nome como está no cartão, só com letras e até ${LONGEST_HOLDER} caracteres.`;
  }
  return problems;
}

/**
 * O cartão digitado, na forma que a biblioteca do provedor recebe.
 *
 * @param {CardFields} fields campos já conferidos por {@link cardProblems}
 * @returns {Card}
 */
export function readCard(fields) {
  const { month, year } = /** @type {{ month: number, year: number }} */ (
    expiryOf(fields.cardExpiry)
  );
  return {
    number: numberOf(fields.cardNumber),
    expMonth: String(month).padStart(2, '0'),
    expYear: String(year),
    securityCode: fields.cardSecurityCode,
    holder: holderOf(fields.cardHolder),
  };
}

/**
 * O número em grupos de quatro algarismos, como está impresso.
 *
 * @param {string} typed
 * @returns {string}
 */
export function formatCardNumber(typed) {
  return (typed.replace(/[^0-9]/g, '').match(/.{1,4}/g) ?? []).join(' ');
}

/**
 * A validade com a barra entre o mês e o ano, que o teclado numérico do celular não tem.
 *
 * A barra só aparece depois do terceiro algarismo: posta logo depois do segundo, apagar o que foi
 * digitado a traria de volta, e a pessoa não conseguiria corrigir o mês.
 *
 * @param {string} typed
 * @returns {string}
 */
export function formatExpiry(typed) {
  const digits = typed.replace(/[^0-9]/g, '');
  return digits.length > 2 ? `${digits.slice(0, 2)}/${digits.slice(2, 6)}` : digits;
}
