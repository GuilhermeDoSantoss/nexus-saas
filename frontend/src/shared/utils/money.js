/**
 * Valores em dinheiro, escritos para uma pessoa.
 *
 * Um valor é um número inteiro de centavos, na interface como no backend: somar ou comparar valores
 * como 49,90 em ponto flutuante dá respostas com um centavo de diferença. A divisão por 100 abaixo
 * só prepara o texto, e nada é calculado a partir do resultado dela.
 *
 * Só existe o real aqui porque é a única moeda do produto. Um valor em outra não tem significado
 * nesta função, e não pode ser passado a ela.
 */

const REAIS = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

/**
 * Um valor em reais, como texto.
 *
 * @param {number} cents o valor, um número inteiro de centavos
 * @returns {string} por exemplo "R$ 49,90", com um espaço que não quebra a linha
 * @throws {TypeError} quando o valor não é um número inteiro: é um defeito de quem chama, e um
 *   preço arredondado na tela o esconderia
 */
export function formatReais(cents) {
  if (!Number.isInteger(cents)) {
    throw new TypeError('An amount of money is a whole number of cents');
  }
  return REAIS.format(cents / 100);
}
