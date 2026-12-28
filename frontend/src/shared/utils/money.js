/**
 * Amounts of money, written for a person.
 *
 * An amount is a whole number of cents, in the interface as in the backend: adding or comparing
 * values such as 49.90 in floating point gives answers that are a cent off. The division by 100
 * below only prepares the text, and nothing is calculated from its result.
 *
 * Only the real exists here because it is the only currency of the product. An amount in another
 * one has no meaning in this function, and must not be passed to it.
 */

const REAIS = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

/**
 * An amount in reais, as text.
 *
 * @param {number} cents the amount, a whole number of cents
 * @returns {string} for instance "R$ 49,90", with a space that does not break the line
 * @throws {TypeError} when the amount is not a whole number: it is a defect of whoever calls, and
 *   a rounded price on the screen would hide it
 */
export function formatReais(cents) {
  if (!Number.isInteger(cents)) {
    throw new TypeError('An amount of money is a whole number of cents');
  }
  return REAIS.format(cents / 100);
}
