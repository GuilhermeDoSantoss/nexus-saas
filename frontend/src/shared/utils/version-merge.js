/**
 * O que acontece com um formulário quando outra pessoa mudou, nesse meio-tempo, o recurso que ele
 * edita.
 *
 * Várias pessoas podem mudar o mesmo projeto ou tarefa. Um formulário é aberto em uma versão (a
 * base); quando é enviado, a API pode responder `412`: o recurso agora está em outra versão (a
 * atual). Duas coisas precisam valer a partir daí, e é neste módulo que as duas são decididas:
 *
 * - Nada do que a pessoa digitou se perde. Um campo que ela mudou mantém o que ela escreveu.
 * - Nada do que outra pessoa mudou é sobrescrito sem ser visto. Um campo que a pessoa não tocou
 *   recebe o valor atual, e assim o próximo salvamento não traz um valor antigo de volta. Um campo
 *   que as duas mudaram, para valores diferentes, é um conflito: o formulário mantém o que a pessoa
 *   escreveu, a tela mostra o valor atual ao lado, e só um salvamento feito depois disso, de
 *   propósito, o substitui.
 *
 * A comparação é por campo e por valor, com `===`: quem chama compara valores que já normalizou do
 * jeito que a API os guarda (um nome sem espaços em volta, uma descrição ausente como `null`).
 * Funções puras: nenhuma requisição, nenhum documento.
 */

/**
 * @template {Record<string, unknown>} T
 * @typedef {object} MergeResult
 * @property {T} values o que o formulário mostra daqui em diante: o valor da pessoa nos campos que
 *   ela mudou, o atual nos outros
 * @property {Array<keyof T & string>} adopted campos que a pessoa não tinha tocado e que outra
 *   mudou: agora mostram o valor atual
 * @property {Array<{ field: keyof T & string, mine: unknown, theirs: unknown }>} conflicts campos
 *   que as duas mudaram, para valores diferentes: `mine` fica no formulário, `theirs` é o valor
 *   atual
 */

/**
 * Traz um formulário para a versão atual do que ele edita.
 *
 * @template {Record<string, unknown>} T
 * @param {object} versions
 * @param {Array<keyof T & string>} versions.fields os campos que o formulário edita
 * @param {T} versions.base os valores com que o formulário foi aberto
 * @param {T} versions.typed os valores no formulário agora
 * @param {T} versions.current os valores da versão em vigor
 * @returns {MergeResult<T>}
 */
export function mergeWithCurrent({ fields, base, typed, current }) {
  const values = /** @type {T} */ ({});
  /** @type {MergeResult<T>['adopted']} */
  const adopted = [];
  /** @type {MergeResult<T>['conflicts']} */
  const conflicts = [];
  for (const field of fields) {
    const mineChanged = typed[field] !== base[field];
    const theirsChanged = current[field] !== base[field];
    if (!mineChanged) {
      values[field] = current[field];
      if (theirsChanged) {
        adopted.push(field);
      }
    } else {
      values[field] = typed[field];
      // As duas chegaram ao mesmo valor: não há entre o que escolher.
      if (theirsChanged && typed[field] !== current[field]) {
        conflicts.push({ field, mine: typed[field], theirs: current[field] });
      }
    }
  }
  return { values, adopted, conflicts };
}

/**
 * Os campos de um formulário que diferem da versão com que ele foi aberto: o que uma atualização
 * parcial envia. Um campo que a pessoa não mudou fica de fora, e por isso nunca sobrescreve o que
 * outra fez nele.
 *
 * @template {Record<string, unknown>} T
 * @param {object} versions
 * @param {Array<keyof T & string>} versions.fields os campos que o formulário edita
 * @param {T} versions.base os valores com que o formulário foi aberto
 * @param {T} versions.typed os valores no formulário agora
 * @returns {Partial<T>} só os campos que mudaram; vazio quando nenhum mudou
 */
export function changedFields({ fields, base, typed }) {
  const changes = /** @type {Partial<T>} */ ({});
  for (const field of fields) {
    if (typed[field] !== base[field]) {
      changes[field] = typed[field];
    }
  }
  return changes;
}
