/**
 * Quem participa de um projeto, lido por inteiro: os identificadores de que uma tela precisa antes
 * de oferecer uma escolha entre os participantes.
 *
 * A lista na tela (participant-list.js) lê uma página por vez. Uma escolha não pode: o diálogo que
 * adiciona pessoas tem de marcar quem já participa, e o filtro das tarefas tem de oferecer todos a
 * quem uma tarefa pode ser atribuída. Esses leem todos os participantes, até um limite.
 *
 * Quem pode receber uma tarefa é um grupo menor. Um leitor participa de projetos e não pode receber
 * tarefa (`422 task.assignee_not_eligible`), e a lista de participantes não diz o papel de ninguém:
 * ele vem da lista de membros, que os papéis que atribuem tarefas podem ler.
 */
import { LARGEST_PAGE } from '../../shared/api/cursor-pager.js';
import { listMembers } from '../../shared/api/organization-members.js';
import { itemsOf, readPages } from '../../shared/api/read-pages.js';
import { isResourceId } from '../../shared/utils/identifiers.js';
import { listParticipants } from './projects-api.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * Os identificadores das pessoas de uma página de uma lista, só os que têm a forma de um.
 *
 * @param {unknown} result uma página, como a API a respondeu
 * @returns {string[]}
 */
export function identifiersOf(result) {
  return itemsOf(result)
    .map((item) => item?.identityId)
    .filter(isResourceId);
}

/**
 * Lê quem participa de um projeto.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {AbortSignal} [signal] cancela as leituras quando interrompido
 * @returns {Promise<{ ids: Set<string>, complete: boolean }>} os identificadores, na ordem da
 *   lista; `complete` é false quando o projeto tem mais participantes do que se lê
 */
export async function readParticipantIds(scope, projectId, signal) {
  const ids = /** @type {Set<string>} */ (new Set());
  const complete = await readPages(
    (cursor) => listParticipants(scope, projectId, { cursor, limit: LARGEST_PAGE, signal }),
    (result) => {
      identifiersOf(result).forEach((id) => ids.add(id));
      return true;
    },
  );
  return { ids, complete };
}

/**
 * Lê a quem uma tarefa de um projeto pode ser atribuída: os participantes que não são leitores.
 *
 * A resposta é uma cortesia, como tudo o que uma tela oferece: alguém pode sair do projeto ou mudar
 * de papel antes de a tarefa ser salva, e aí o backend recusa a atribuição.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {AbortSignal} [signal] cancela as leituras quando interrompido
 * @returns {Promise<Array<import('../../shared/api/organization-members.js').Member>>} os membros,
 *   na ordem da lista de membros, com o nome que cada um tem
 * @throws {import('../../shared/api/problem.js').ApiError} `403` quando o papel não recebe a lista
 *   de membros, ou uma falha do serviço
 */
export async function readAssignableMembers(scope, projectId, signal) {
  const { ids } = await readParticipantIds(scope, projectId, signal);
  const missing = new Set(ids);
  const assignable = [];
  if (missing.size === 0) {
    return assignable;
  }
  await readPages(
    (cursor) => listMembers(scope, { status: 'ACTIVE', cursor, limit: LARGEST_PAGE, signal }),
    (result) => {
      for (const member of itemsOf(result)) {
        if (missing.delete(member?.identityId) && member.role !== 'VIEWER') {
          assignable.push(member);
        }
      }
      // Todos os participantes foram encontrados: o resto da organização não importa aqui.
      return missing.size > 0;
    },
  );
  return assignable;
}
