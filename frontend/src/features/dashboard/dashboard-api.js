/**
 * Os números de uma organização, para a visão geral dela. Os eventos mais recentes são lidos da
 * trilha de auditoria (audit-trail.js).
 *
 * Contrato do backend (openapi/nexus-api.yaml), sob `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET /summary?today=AAAA-MM-DD   os projetos por situação, as tarefas dos ativos por situação,
 *                                   quantas tarefas em aberto estão atrasadas, e os membros ativos.
 *                                   Todo papel o lê, sobre o que pode ler: `scope` diz se os
 *                                   números são da organização inteira ou só dos projetos de que a
 *                                   pessoa participa. `activeMembers` é null para um papel que não
 *                                   pode ver as pessoas.
 *
 * Os totais são contados pelo backend. Nada aqui percorre as páginas de uma lista para somá-los: os
 * números seriam de instantes diferentes, e isso custaria uma requisição por página por projeto.
 */
import { withQuery } from '../../shared/api/http-client.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * @typedef {object} Summary
 * @property {'ORGANIZATION' | 'ASSIGNED'} scope o que os projetos e as tarefas cobrem: todos os da
 *   organização, ou os projetos de que a pessoa participa
 * @property {{ active: number, archived: number }} projects os projetos, por situação
 * @property {{ todo: number, inProgress: number, blocked: number, done: number, canceled: number,
 *   overdue: number }} tasks as tarefas dos projetos ativos, por situação; `overdue` faz parte das
 *   que estão em aberto
 * @property {number | null} activeMembers quantas pessoas participam da organização; null para um
 *   papel que não pode vê-las, o que não é zero
 */

/**
 * Lê os números da organização.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} options
 * @param {string} options.today o dia onde a pessoa está, `AAAA-MM-DD` (dates.js): um prazo não tem
 *   fuso horário, então só o navegador sabe se ele passou
 * @param {AbortSignal} [options.signal] cancela a requisição quando abortado
 * @returns {Promise<Summary>}
 * @throws {import('../../shared/api/problem.js').ApiError} uma recusa da organização ou uma falha
 *   do serviço
 */
export async function readSummary(scope, { today, signal }) {
  return /** @type {Summary} */ (await scope.request(withQuery('/summary', { today }), { signal }));
}
