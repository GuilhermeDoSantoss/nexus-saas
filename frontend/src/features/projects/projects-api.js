/**
 * Os projetos de uma organização: a lista, um projeto, os seus participantes e o seu histórico. Os
 * nomes das pessoas são lidos por organization-collaborators.js, e o consumo do plano por
 * plan-usage-api.js.
 *
 * Contrato do backend (openapi/nexus-api.yaml), todo caminho sob
 * `/app/api/v1/organizations/{tenantId}`:
 *
 *   GET    /projects?limit=&cursor=           do mais novo ao mais antigo. Proprietário e
 *                                             administrador recebem todos os projetos; os outros
 *                                             papéis, os de que participam. O contrato não tem
 *                                             filtro.
 *   POST   /projects                          `{ name, description? }`: cria um projeto. `409
 *                                             entitlements.quota_exceeded` quando o plano não tem
 *                                             vaga. Sem chave de idempotência.
 *   GET    /projects/{id}                     um projeto, com o `ETag` da sua versão. `404
 *                                             project.not_found` para um que não existe, é de
 *                                             outra organização ou não é visível para o papel: a
 *                                             mesma resposta para os três.
 *   PATCH  /projects/{id}                     `{ name?, description? }` com `If-Match`. Um campo
 *                                             ausente mantém o valor; `description: null` o
 *                                             remove. `412` quando a versão não é mais a nomeada,
 *                                             `409 project.archived` para um arquivado.
 *   DELETE /projects/{id}                     com `If-Match`: arquiva. Nada é apagado; o projeto
 *                                             passa a ser só para consulta e devolve a sua vaga.
 *                                             Não tem volta.
 *   GET    /projects/{id}/members             os participantes: identificador e data, sem nome.
 *   PUT    /projects/{id}/members/{identity}  adiciona um participante; repetir não muda nada.
 *   DELETE /projects/{id}/members/{identity}  remove um participante; na mesma transação, as
 *                                             tarefas que a pessoa tinha no projeto ficam sem
 *                                             responsável. Repetir não muda nada.
 *   GET    /projects/{id}/history             o que aconteceu com o projeto, do mais antigo ao
 *                                             mais recente. Só para proprietário, administrador
 *                                             e gestor.
 *
 * Toda requisição passa pelo escopo da organização na tela (organization-scope.js), e um
 * identificador só entra em um caminho depois de ter a forma conferida (resource-path.js). A
 * etiqueta de uma versão é devolvida exatamente como foi recebida (http-client.js). Nada aqui é
 * repetido em uma falha: as telas decidem o que uma falha significa.
 *
 * Quem pode fazer o quê é decidido pelo backend em cada requisição, com o papel que a pessoa tem
 * naquele momento.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { resourcePath } from '../../shared/api/resource-path.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/**
 * @typedef {object} Project
 * @property {string} id identificador do projeto
 * @property {string} name nome do projeto; dado digitado por uma pessoa, escrito como texto
 * @property {string | null} description do que o projeto trata, quando alguém escreveu
 * @property {'ACTIVE' | 'ARCHIVED'} status um projeto arquivado é só para consulta, para sempre
 * @property {string} createdAt instante em que foi criado
 * @property {string} updatedAt instante da última mudança
 */

/**
 * @typedef {object} Participant
 * @property {string} identityId identificador da pessoa na plataforma
 * @property {string} assignedAt instante em que a pessoa passou a participar
 */

/**
 * @typedef {object} ProjectHistoryEvent
 * @property {string} id identificador do registro
 * @property {string} occurredAt instante em que aconteceu
 * @property {string} action o que aconteceu, do catálogo fechado do backend (`project.created`)
 * @property {import('../../shared/utils/audit-events.js').AuditActor} actor quem fez
 * @property {{ identityId: string, currentDisplayName: string | null } | null} member quem entrou
 *   ou saiu do projeto; null quando o registro não é sobre uma pessoa
 */

/**
 * O caminho de um projeto, ou do que pertence a ele, a partir do identificador que a API respondeu.
 */
const projectPath = (projectId, rest = '') => `${resourcePath('/projects', projectId)}${rest}`;

/**
 * Lê uma página dos projetos que esta pessoa recebe, do mais novo ao mais antigo.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} page
 * @param {string | null} page.cursor posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Project[], nextCursor }`, conferido pelo paginador
 * @throws {import('../../shared/api/problem.js').ApiError} uma recusa da organização ou uma falha
 *   do serviço
 */
export function listProjects(scope, { cursor, limit, signal }) {
  return scope.request(withQuery('/projects', { limit, cursor }), { signal });
}

/**
 * Cria um projeto.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {object} project
 * @param {string} project.name nome do projeto
 * @param {string | null} project.description do que ele trata; null para nada
 * @returns {Promise<Project>} o projeto como foi gravado
 * @throws {import('../../shared/api/problem.js').ApiError} `409 entitlements.quota_exceeded` quando
 *   o plano não tem vaga, `400` para um nome ou uma descrição que a API recusa, `403` quando o
 *   papel não cria projetos
 */
export async function createProject(scope, { name, description }) {
  // Uma descrição ausente fica de fora: a criação aceita texto, e a falta dele significa "nenhuma".
  const body = description === null ? { name } : { name, description };
  return /** @type {Project} */ (await scope.request('/projects', { method: 'POST', body }));
}

/**
 * Lê um projeto com a etiqueta da versão lida.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição quando abortado
 * @returns {Promise<{ value: Project, etag: string }>}
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.not_found` quando não há
 *   esse projeto para esta pessoa
 */
export function readProject(scope, projectId, { signal } = {}) {
  return scope.requestVersioned(projectPath(projectId), { signal });
}

/**
 * Muda o nome ou a descrição de um projeto, sobre a versão que a pessoa viu.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {{ name?: string, description?: string | null }} changes só os campos que mudam;
 *   `description: null` remove a descrição
 * @param {string} etag a etiqueta da versão sobre a qual a mudança foi feita, como foi recebida
 * @returns {Promise<{ value: Project, etag: string }>} o projeto como foi gravado, com a nova
 *   etiqueta
 * @throws {import('../../shared/api/problem.js').ApiError} `412 project.version_mismatch` quando o
 *   projeto mudou nesse meio tempo, `409 project.archived`, `404 project.not_found`, `403` quando o
 *   papel não permite
 */
export function updateProject(scope, projectId, changes, etag) {
  return scope.requestVersioned(projectPath(projectId), {
    method: 'PATCH',
    body: changes,
    ifMatch: etag,
  });
}

/**
 * Arquiva um projeto, sobre a versão que a pessoa viu.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {string} etag a etiqueta da versão na tela, como foi recebida
 * @returns {Promise<unknown>} nada: a API responde `204`
 * @throws {import('../../shared/api/problem.js').ApiError} `412 project.version_mismatch` quando o
 *   projeto mudou nesse meio tempo, o que inclui já ter sido arquivado
 */
export function archiveProject(scope, projectId, etag) {
  return scope.request(projectPath(projectId), { method: 'DELETE', ifMatch: etag });
}

/**
 * Lê uma página dos participantes de um projeto.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {object} page
 * @param {string | null} page.cursor posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Participant[], nextCursor }`, conferido pelo paginador
 */
export function listParticipants(scope, projectId, { cursor, limit, signal }) {
  return scope.request(withQuery(projectPath(projectId, '/members'), { limit, cursor }), {
    signal,
  });
}

/**
 * Adiciona uma pessoa da organização a um projeto. Adicionar quem já participa não muda nada.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {string} identityId identificador da pessoa, como a API o respondeu
 * @returns {Promise<unknown>} nada: a API responde `204`
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.member_not_found` quando a
 *   pessoa não é membro ativo da organização, `409 project.archived`, `403`
 */
export function addParticipant(scope, projectId, identityId) {
  return scope.request(resourcePath(projectPath(projectId, '/members'), identityId), {
    method: 'PUT',
  });
}

/**
 * Remove um participante de um projeto; as tarefas que a pessoa tinha nele ficam sem responsável.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {string} identityId identificador da pessoa, como a API o respondeu
 * @returns {Promise<unknown>} nada: a API responde `204`
 * @throws {import('../../shared/api/problem.js').ApiError} as mesmas recusas de {@link
 *   addParticipant}
 */
export function removeParticipant(scope, projectId, identityId) {
  return scope.request(resourcePath(projectPath(projectId, '/members'), identityId), {
    method: 'DELETE',
  });
}

/**
 * Lê uma página do histórico de um projeto, do mais antigo ao mais recente.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId identificador do projeto
 * @param {object} page
 * @param {string | null} page.cursor posição da página; null para a primeira
 * @param {number} page.limit registros por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: ProjectHistoryEvent[], nextCursor }`, conferido pelo
 *   paginador
 * @throws {import('../../shared/api/problem.js').ApiError} `403` quando o papel não lê o histórico,
 *   `404 project.not_found` quando não há esse projeto para esta pessoa
 */
export function listProjectHistory(scope, projectId, { cursor, limit, signal }) {
  return scope.request(withQuery(projectPath(projectId, '/history'), { limit, cursor }), {
    signal,
  });
}
