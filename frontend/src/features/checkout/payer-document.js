/**
 * O CPF ou o CNPJ de quem paga, que o provedor exige para criar qualquer cobrança.
 *
 * As regras são as do backend (PayerDocument), copiadas para um erro de digitação ser dito no campo
 * antes do envio. O backend confere de novo, e só o provedor sabe se o documento existe.
 *
 * O documento fica na memória da página enquanto o formulário existe. Ele nunca vai para o
 * endereço, para o armazenamento do navegador, nem para uma mensagem.
 */

/** Como as pessoas escrevem um documento: com pontos, barra, hífen e espaços. */
const PUNCTUATION = /[./\s-]/g;

const CPF = /^[0-9]{11}$/;

/** Doze letras ou dígitos e dois dígitos verificadores, que nunca são letras. */
const CNPJ = /^[0-9A-Z]{12}[0-9]{2}$/;

/** Um documento escrito com pontuação tem 18 caracteres; o que passa muito disso não é um. */
const LONGEST_WRITTEN = 32;

/**
 * O valor de um caractere na conta: a distância dele até o zero. Para os algarismos é o próprio
 * número, e para as letras de um CNPJ é a regra da Receita Federal.
 */
const valueAt = (text, index) => text.charCodeAt(index) - '0'.charCodeAt(0);

/**
 * O dígito que os primeiros `length` caracteres pedem. Os pesos crescem da direita para a esquerda
 * a partir de 2; no CNPJ voltam a 2 depois do 9, e no CPF nunca chegam a voltar.
 */
function checkDigit(text, length) {
  const largestWeight = CPF.test(text) ? 11 : 9;
  let sum = 0;
  let weight = 2;
  for (let index = length - 1; index >= 0; index -= 1) {
    sum += valueAt(text, index) * weight;
    weight = weight === largestWeight ? 2 : weight + 1;
  }
  const rest = sum % 11;
  return rest < 2 ? 0 : 11 - rest;
}

/**
 * Lê um documento como alguém o escreveu, com ou sem pontuação.
 *
 * @param {unknown} written o que foi digitado
 * @returns {string | null} o documento sem pontuação, ou null quando não é um CPF nem um CNPJ
 *   possível
 */
export function readPayerDocument(written) {
  if (typeof written !== 'string' || written.length > LONGEST_WRITTEN) {
    return null;
  }
  const bare = written.replace(PUNCTUATION, '').toUpperCase();
  const shaped = CPF.test(bare) || CNPJ.test(bare);
  // Um caractere repetido do começo ao fim passa na conta dos dígitos e nunca foi emitido.
  if (!shaped || new Set(bare).size === 1) {
    return null;
  }
  const first = bare.length - 2;
  return checkDigit(bare, first) === valueAt(bare, first) &&
    checkDigit(bare, first + 1) === valueAt(bare, first + 1)
    ? bare
    : null;
}
