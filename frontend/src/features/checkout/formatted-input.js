/**
 * Reescreve um campo enquanto ele é digitado: os grupos de um cartão, a barra de uma validade, o
 * hífen de um telefone.
 *
 * Só com o cursor no fim: reescrever o valor leva o cursor para o fim, e quem corrige um algarismo
 * no meio do número seria arrastado a cada tecla.
 *
 * @param {HTMLInputElement} input
 * @param {(typed: string) => string} format o texto como deve aparecer
 */
export function formatWhileTyping(input, format) {
  input.addEventListener('input', () => {
    if (input.selectionStart === input.value.length) {
      input.value = format(input.value);
    }
  });
}
