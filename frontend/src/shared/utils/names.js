/**
 * Nomes digitados por pessoas: de uma organização, de um projeto, o título de uma tarefa.
 *
 * O backend guarda todos do mesmo jeito (caracteres compostos, um espaço entre palavras, nenhum em
 * volta) e conta o comprimento depois disso. O formulário faz o mesmo, para que um nome que só
 * difere por espaços não seja enviado como mudança, e um que o backend aceitaria não seja recusado
 * aqui pelo jeito como foi digitado. O backend normaliza e valida de novo e é a única autoridade.
 */

/**
 * Um nome como a API o guarda.
 *
 * @param {unknown} value o que o campo contém
 * @returns {string} vazio quando só há espaço em branco
 */
export function normalizeName(value) {
  return String(value ?? '')
    .normalize('NFC')
    .replace(/\s+/gu, ' ')
    .trim();
}

/**
 * O comprimento de um nome como a API o conta: em caracteres como uma pessoa os vê (pontos de
 * código), e não nas unidades em que um texto é guardado.
 *
 * @param {string} name o nome, já normalizado
 * @returns {number}
 */
export function nameLength(name) {
  return Array.from(name).length;
}
