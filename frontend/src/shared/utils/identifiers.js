/**
 * A forma dos identificadores que a interface recebe da API e depois põe em um endereço.
 *
 * Um identificador é um dado: chega em uma resposta, viaja no endereço de uma página e volta como
 * parte do caminho de uma requisição. Este módulo é o único lugar que diz que forma ele tem. Assim
 * a conferência feita antes de montar um caminho (organization-scope.js) e a feita ao ler um
 * endereço (app-routes.js) não podem se afastar uma da outra.
 *
 * Nada disso é controle de acesso. Um identificador bem formado da organização de outra pessoa
 * passa aqui e é recusado pelo backend, que o resolve contra a membership ativa da pessoa.
 */

/**
 * Forma de texto canônica de um UUID versão 4, em maiúsculas ou minúsculas: a que o backend aceita
 * para o identificador de uma organização (TenantId) e de uma pessoa (IdentityId). Ele também
 * confere a variante (o primeiro dígito do quarto grupo), e isto também.
 */
const VERSION_4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

/**
 * Forma de texto canônica de um UUID de qualquer versão: a do identificador de tudo o mais que a
 * API nomeia dentro de uma organização (um membro, um convite, um projeto, uma tarefa).
 */
const RESOURCE_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Diz se um valor tem a forma do identificador de uma organização.
 *
 * @param {unknown} value o que um endereço, uma resposta ou quem chama forneceu
 * @returns {value is string} true só para a forma de texto canônica de um UUID versão 4
 */
export function isOrganizationId(value) {
  return typeof value === 'string' && VERSION_4.test(value);
}

/**
 * Diz se um valor tem a forma do identificador de uma pessoa.
 *
 * Mais rigorosa do que {@link isResourceId}, e perguntada antes de um identificador vindo de um
 * endereço entrar em uma consulta: o backend recusa a requisição inteira quando ele não é um UUID
 * versão 4.
 *
 * @param {unknown} value o que um endereço forneceu
 * @returns {value is string} true só para a forma de texto canônica de um UUID versão 4
 */
export function isIdentityId(value) {
  return typeof value === 'string' && VERSION_4.test(value);
}

/**
 * Diz se um valor tem a forma do identificador de um recurso de uma organização.
 *
 * Perguntada antes de um identificador recebido em uma resposta virar um segmento do caminho de uma
 * requisição: o que não for um identificador nunca chega a um caminho.
 *
 * @param {unknown} value o que uma resposta ou quem chama forneceu
 * @returns {value is string} true só para a forma de texto canônica de um UUID
 */
export function isResourceId(value) {
  return typeof value === 'string' && RESOURCE_ID.test(value);
}
