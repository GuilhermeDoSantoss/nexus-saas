/**
 * As pessoas de uma organização: as mudanças nos membros e os convites que trazem novos. A lista
 * dos membros também é lida por outra tela e fica em shared (organization-members.js).
 *
 * Contrato do backend (openapi/nexus-api.yaml), com todos os caminhos sob
 * `/app/api/v1/organizations/{tenantId}`:
 *
 *   PATCH  /members/{identityId}             `{ role }`: muda o papel de um membro.
 *   DELETE /members/{identityId}             remove um membro. Na mesma transação, a pessoa sai dos
 *                                            projetos, todas as tarefas atribuídas a ela perdem o
 *                                            responsável e os convites pendentes que ela emitiu são
 *                                            revogados.
 *   GET    /invitations?limit=&cursor=       os convites, os mais novos primeiro, com a situação em
 *                                            vigor. Nunca o token. Para proprietário e
 *                                            administrador.
 *   POST   /invitations                      `{ email, role }`: cria um convite e responde o token
 *                                            dele, esta única vez. O backend não envia e-mail: quem
 *                                            convida entrega o link.
 *   DELETE /invitations/{invitationId}       revoga um convite pendente.
 *
 * Toda requisição passa pelo escopo da organização na tela (organization-scope.js), então nenhuma
 * pode se dirigir a outra organização, e todas são canceladas quando a pessoa sai. Um identificador
 * recebido em uma resposta tem a forma conferida antes de virar parte de um caminho
 * (resource-path.js). Nenhuma das mudanças leva uma chave de idempotência, porque a API não oferece
 * nenhuma para elas: uma mudança que termina sem resposta nunca é repetida aqui, e a tela manda a
 * pessoa conferir a lista primeiro.
 *
 * Quem pode fazer o quê é decidido pelo backend a cada requisição, com o papel que a pessoa tem
 * naquele momento.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from '../../shared/api/problem.js';
import { resourcePath } from '../../shared/api/resource-path.js';
import { invitationLink } from './invitation-token.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */
/** @typedef {import('../../shared/utils/roles.js').RoleCode} RoleCode */

/**
 * @typedef {object} Invitation
 * @property {string} id o identificador do convite
 * @property {string} email o endereço para o qual o convite foi emitido; um dado, escrito como
 *   texto
 * @property {RoleCode} role o papel que o convite concede
 * @property {'PENDING' | 'ACCEPTED' | 'REVOKED' | 'EXPIRED'} status a situação em vigor
 * @property {string} invitedBy o identificador de quem o emitiu
 * @property {string} createdAt o instante em que foi criado
 * @property {string} expiresAt o instante em que deixa de ser aceito
 */

/**
 * @typedef {object} CreatedInvitation
 * @property {string} email o endereço para o qual o convite foi emitido, como foi guardado
 * @property {RoleCode} role o papel que o convite concede
 * @property {string} expiresAt o instante em que deixa de ser aceito
 * @property {string} link o link a entregar, com o token no fragmento. Só existe neste valor: a API
 *   nunca o responde de novo
 */

/**
 * Muda o papel de um membro.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} identityId o identificador do membro, como a lista o respondeu
 * @param {RoleCode} role o novo papel
 * @returns {Promise<unknown>} `{ identityId, role }` como foi guardado
 * @throws {ApiError} `403` quando o papel de quem pede não permite, `409 organization.last_owner`
 *   quando o membro é o único proprietário, e as outras recusas do contrato
 */
export function changeMemberRole(scope, identityId, role) {
  return scope.request(resourcePath('/members', identityId), { method: 'PATCH', body: { role } });
}

/**
 * Remove um membro da organização.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} identityId o identificador do membro, como a lista o respondeu
 * @returns {Promise<unknown>} nada: a API responde `204`
 * @throws {ApiError} as mesmas recusas de {@link changeMemberRole}
 */
export function removeMember(scope, identityId) {
  return scope.request(resourcePath('/members', identityId), { method: 'DELETE' });
}

/**
 * Lê uma página dos convites da organização, os mais novos primeiro.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} page
 * @param {string | null} page.cursor a posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Invitation[], nextCursor }`, conferido pelo paginador
 * @throws {ApiError} `403` quando o papel não pode listar convites, ou uma falha do serviço
 */
export function listInvitations(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/invitations', { limit, cursor }), { signal });
}

/**
 * Cria um convite e devolve o link a entregar.
 *
 * O token chega uma vez e vira o link aqui mesmo, então nenhuma outra parte da tela o tem solto.
 * Uma resposta sem um token utilizável é informada como uma mudança de resultado desconhecido, que
 * é o que ela é para a pessoa: o convite pode existir, e o link dele não pode ser mostrado. O
 * remédio é o mesmo de um link perdido: revogar e criar outro.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} invitation
 * @param {string} invitation.email o endereço da pessoa convidada
 * @param {RoleCode} invitation.role o papel que o convite concede
 * @returns {Promise<CreatedInvitation>} o convite com o link
 * @throws {ApiError} `409 invitation.already_pending` quando o endereço já tem um convite pendente,
 *   `400 invitation.invalid_email`, `403` quando quem pede não pode conceder o papel, e as outras
 *   recusas do contrato
 */
export async function createInvitation(scope, { email, role }) {
  const created = /** @type {Record<string, unknown> | null} */ (
    await scope.request('/invitations', { method: 'POST', body: { email, role } })
  );
  const link = invitationLink(created?.token);
  if (link === null || typeof created?.email !== 'string') {
    throw new ApiError({ status: 201, code: UNEXPECTED_RESPONSE_CODE, write: true });
  }
  return {
    email: created.email,
    role: /** @type {RoleCode} */ (created.role),
    expiresAt: /** @type {string} */ (created.expiresAt),
    link,
  };
}

/**
 * Revoga um convite pendente: o link dele deixa de ser aceito.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} invitationId o identificador do convite, como a lista o respondeu
 * @returns {Promise<unknown>} nada: a API responde `204`
 * @throws {ApiError} `409 invitation.not_pending` quando ele já foi aceito, revogado ou expirou,
 *   `404 invitation.not_found`, `403` quando o papel não permite
 */
export function revokeInvitation(scope, invitationId) {
  return scope.request(resourcePath('/invitations', invitationId), { method: 'DELETE' });
}
