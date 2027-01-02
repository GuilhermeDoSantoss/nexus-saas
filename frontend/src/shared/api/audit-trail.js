/**
 * A trilha de auditoria de uma organização: quem fez o quê, em que item e quando.
 *
 *   GET /app/api/v1/organizations/{tenantId}/audit
 *         ?action=&resourceType=&resourceId=&from=&to=&limit=&cursor=
 *
 * Os eventos mais novos primeiro. Os filtros são exatos e se somam ("e"). `from` é incluído e `to`
 * não, e os dois são instantes. Um cursor só continua os filtros para os quais foi emitido: com
 * outros ele é recusado, e o paginador volta à primeira página (cursor-pager.js).
 *
 * Respondida só a proprietário e administrador. A trilha só recebe acréscimos e guarda
 * identificadores, nunca o nome de um projeto, de uma tarefa ou de uma pessoa convidada
 * (docs/architecture/AUDIT.md). O único nome nela é o nome atual de quem agiu.
 *
 * Não há filtro por pessoa: o contrato não tem nenhum.
 */
import { withQuery } from './http-client.js';

/** @typedef {import('../utils/audit-events.js').AuditEvent} AuditEvent */

/**
 * Lê uma página da trilha.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {object} options
 * @param {string | null} [options.action] só esta ação, como o catálogo a nomeia
 * @param {string | null} [options.resourceType] só eventos deste tipo de item
 * @param {string | null} [options.resourceId] só eventos deste item
 * @param {string | null} [options.from] só a partir deste instante, ele incluído
 * @param {string | null} [options.to] só antes deste instante
 * @param {string | null} [options.cursor] a posição da página; null para a primeira
 * @param {number} options.limit eventos por página
 * @param {AbortSignal} [options.signal] cancela a requisição quando abortado
 * @returns {Promise<{ items: AuditEvent[], nextCursor: string | null }>}
 * @throws {import('./problem.js').ApiError} `403` para um papel que não lê a trilha
 */
export async function listAuditEvents(
  scope,
  { action, resourceType, resourceId, from, to, cursor, limit, signal },
) {
  return /** @type {{ items: AuditEvent[], nextCursor: string | null }} */ (
    await scope.request(
      withQuery('/audit', { action, resourceType, resourceId, from, to, limit, cursor }),
      { signal },
    )
  );
}
