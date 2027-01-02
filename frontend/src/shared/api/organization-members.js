/**
 * A lista administrativa dos membros de uma organização: nome, papel, situação e datas.
 *
 *   GET /app/api/v1/organizations/{tenantId}/members?status=&limit=&cursor=
 *
 * Lida pela tela que administra os membros e pela que atribui uma tarefa, que precisa do papel de
 * cada pessoa: um leitor não pode receber uma. É por isso que está aqui, e não em nenhuma das duas.
 * O que muda um membro fica na tela que o oferece (features/members).
 *
 * Respondida a proprietário, administrador e gestor; o backend decide a cada requisição, com o
 * papel que a pessoa tem naquele momento.
 */
import { withQuery } from './http-client.js';

/** @typedef {import('./organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../utils/roles.js').RoleCode} RoleCode */

/**
 * @typedef {object} Member
 * @property {string} identityId o identificador da pessoa na plataforma
 * @property {string | null} displayName o nome do último acesso da pessoa; um dado, escrito como
 *   texto. `null` para quem não tem um e, sempre, para um membro que foi removido
 * @property {RoleCode} role o papel da pessoa na organização
 * @property {'ACTIVE' | 'REVOKED'} status se a membership está em vigor
 * @property {string} joinedAt o instante em que a membership começou
 * @property {string | null} revokedAt o instante em que foi revogada, quando foi
 */

/**
 * Lê uma página dos membros da organização.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} page
 * @param {'ACTIVE' | 'REVOKED'} page.status quais memberships listar
 * @param {string | null} page.cursor a posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Member[], nextCursor }`, conferido pelo paginador
 * @throws {import('./problem.js').ApiError} `403` quando o papel não pode listar membros, ou uma
 *   falha do serviço
 */
export function listMembers(scope, { status, cursor, limit, signal }) {
  return scope.request(withQuery('/members', { status, limit, cursor }), { signal });
}
