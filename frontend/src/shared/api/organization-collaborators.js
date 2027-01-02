/**
 * As pessoas de uma organização pelo nome, e mais nada sobre elas.
 *
 *   GET /app/api/v1/organizations/{tenantId}/collaborators?limit=&cursor=
 *
 * Todo membro ativo, com o nome do último acesso dele. É o que uma tela lê para escrever um nome
 * onde outra resposta dá um identificador (people-directory.js), e para escolher quem adicionar a
 * um projeto. O papel, a situação e as datas de cada pessoa estão na lista administrativa
 * (organization-members.js), que menos papéis recebem.
 *
 * Respondida a todos os papéis, menos leitor; o backend decide a cada requisição, com o papel que a
 * pessoa tem naquele momento.
 */
import { withQuery } from './http-client.js';

/**
 * @typedef {object} Collaborator
 * @property {string} identityId o identificador da pessoa na plataforma
 * @property {string | null} displayName o nome do último acesso da pessoa, quando há um
 */

/**
 * Lê uma página das pessoas da organização: identificador e nome.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {object} page
 * @param {string | null} page.cursor a posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Collaborator[], nextCursor }`
 * @throws {import('./problem.js').ApiError} `403` para o papel de leitor
 */
export function listCollaborators(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/collaborators', { limit, cursor }), { signal });
}
