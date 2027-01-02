/**
 * As tarefas de um projeto: a lista, uma tarefa, a criação e as mudanças.
 *
 * Contrato do backend (openapi/nexus-api.yaml), com todos os caminhos sob
 * `/app/api/v1/organizations/{tenantId}/projects/{projectId}`:
 *
 *   GET    /tasks?status=&assigneeId=&limit=&cursor=
 *                         as mais novas primeiro. `status` aceita uma situação e `assigneeId`, uma
 *                         pessoa, e o contrato não tem outro filtro: nem para o que está atrasado,
 *                         nem para o que não tem responsável. Um item da lista não traz versão.
 *   POST   /tasks         `{ title, description?, assigneeId?, dueDate? }`: cria uma tarefa, sempre
 *                         em `TODO`. Sem chave de idempotência.
 *   GET    /tasks/{id}    uma tarefa, com a `ETag` da versão dela.
 *   PATCH  /tasks/{id}    qualquer parte de `{ title, description, status, assigneeId, dueDate }`,
 *                         com `If-Match`. Um campo ausente mantém o valor, e `null` remove a
 *                         descrição, o responsável ou o prazo.
 *
 * O que o backend julga antes do quê, em uma mudança (DefaultUpdateTaskUseCase), porque isso decide
 * que recusa a tela recebe:
 *
 *   1. se o projeto existe para a pessoa, e se o papel dela permite a mudança;
 *   2. `409 project.archived`;
 *   3. `409 task.invalid_transition`: a situação pedida não segue a ATUAL;
 *   4. `422` para um responsável que não participa do projeto, ou é leitor;
 *   5. `412 task.version_mismatch`: a versão nomeada não é mais a atual.
 *
 * Assim, uma mudança de situação pedida em uma tarefa que outra pessoa já moveu pode ser recusada
 * pelo terceiro e nunca chegar ao quinto. Os dois dizem o mesmo à pessoa (task-move.js).
 *
 * Toda requisição passa pelo escopo da organização na tela, e um identificador só vira parte de um
 * caminho depois de ter a forma conferida (resource-path.js). Nada aqui é repetido em caso de
 * falha. Quem pode fazer o quê é decidido pelo backend a cada requisição.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { resourcePath } from '../../shared/api/resource-path.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/** @typedef {'TODO' | 'IN_PROGRESS' | 'BLOCKED' | 'DONE' | 'CANCELED'} TaskStatus */

/**
 * @typedef {object} Task
 * @property {string} id o identificador da tarefa
 * @property {string} projectId o identificador do projeto dela
 * @property {string} title o que há para fazer; dado digitado por uma pessoa, escrito como texto
 * @property {string | null} description os detalhes, quando alguém os escreveu
 * @property {TaskStatus} status em que ponto do ciclo de vida a tarefa está (task-view.js)
 * @property {string | null} assigneeId o identificador de quem a faz; null para ninguém
 * @property {string | null} dueDate o dia do prazo, `AAAA-MM-DD`: um dia do calendário, sem hora e
 *   sem fuso; null para nenhum
 * @property {string} createdBy o identificador de quem a criou
 * @property {string} createdAt o instante em que foi criada
 * @property {string} updatedAt o instante da última mudança
 */

/**
 * As partes de uma tarefa que a pessoa escreve em um formulário.
 *
 * @typedef {object} TaskDetails
 * @property {string} title
 * @property {string | null} description
 * @property {string | null} assigneeId
 * @property {string | null} dueDate
 */

/** O caminho das tarefas de um projeto. */
const tasksPath = (projectId) => `${resourcePath('/projects', projectId)}/tasks`;

/**
 * Lê uma página das tarefas de um projeto, as mais novas primeiro.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId o identificador do projeto
 * @param {object} page
 * @param {TaskStatus | null} [page.status] só as tarefas nesta situação; null para todas
 * @param {string | null} [page.assigneeId] só as tarefas desta pessoa; null para as de todos
 * @param {string | null} page.cursor a posição da página; null para a primeira
 * @param {number} page.limit itens por página
 * @param {AbortSignal} [page.signal] cancela a requisição quando abortado
 * @returns {Promise<unknown>} `{ items: Task[], nextCursor }`, conferido pelo paginador
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.not_found` quando o projeto
 *   não existe mais para esta pessoa
 */
export function listTasks(
  scope,
  projectId,
  { status = null, assigneeId = null, cursor, limit, signal },
) {
  return scope.request(withQuery(tasksPath(projectId), { status, assigneeId, limit, cursor }), {
    signal,
  });
}

/**
 * Cria uma tarefa, na primeira situação do ciclo de vida.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId o identificador do projeto
 * @param {TaskDetails} details o que a pessoa escreveu; null para o que ela deixou de fora
 * @returns {Promise<Task>} a tarefa como foi guardada
 * @throws {import('../../shared/api/problem.js').ApiError} `400` para um título, uma descrição ou
 *   um prazo que a API recusa, `422` para um responsável que ela não aceita, `409
 *   project.archived`, `403` quando o papel não cria tarefas
 */
export async function createTask(scope, projectId, details) {
  // O que ficou de fora não é enviado: a criação recebe valores, e a ausência quer dizer "nenhum".
  const body = Object.fromEntries(Object.entries(details).filter(([, value]) => value !== null));
  return /** @type {Task} */ (await scope.request(tasksPath(projectId), { method: 'POST', body }));
}

/**
 * Lê uma tarefa com a `ETag` da versão lida.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId o identificador do projeto
 * @param {string} taskId o identificador da tarefa, como a API o respondeu
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição quando abortado
 * @returns {Promise<{ value: Task, etag: string }>}
 * @throws {import('../../shared/api/problem.js').ApiError} `404 task.not_found`, `404
 *   project.not_found`
 */
export function readTask(scope, projectId, taskId, { signal } = {}) {
  return scope.requestVersioned(resourcePath(tasksPath(projectId), taskId), { signal });
}

/**
 * Muda uma tarefa, sobre a versão que a pessoa viu.
 *
 * @param {OrganizationScope} scope a organização na tela
 * @param {string} projectId o identificador do projeto
 * @param {string} taskId o identificador da tarefa, como a API o respondeu
 * @param {Partial<TaskDetails & { status: TaskStatus }>} changes só o que muda; `null` remove a
 *   descrição, o responsável ou o prazo
 * @param {string} etag a `ETag` da versão sobre a qual a mudança foi feita, como foi recebida
 * @returns {Promise<{ value: Task, etag: string }>} a tarefa como foi guardada, com a nova `ETag`
 * @throws {import('../../shared/api/problem.js').ApiError} as recusas listadas no alto deste módulo
 */
export function updateTask(scope, projectId, taskId, changes, etag) {
  return scope.requestVersioned(resourcePath(tasksPath(projectId), taskId), {
    method: 'PATCH',
    body: changes,
    ifMatch: etag,
  });
}
