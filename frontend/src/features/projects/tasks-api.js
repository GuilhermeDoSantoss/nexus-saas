/**
 * The tasks of a project: the list, one task, its creation and its changes.
 *
 * Backend contract (openapi/nexus-api.yaml), every path under
 * `/app/api/v1/organizations/{tenantId}/projects/{projectId}`:
 *
 *   GET    /tasks?status=&assigneeId=&limit=&cursor=
 *                         newest first. `status` takes one state and `assigneeId` one person, and
 *                         the contract has no other filter: not for what is late, not for what
 *                         has no assignee. An item of the list carries no version.
 *   POST   /tasks         `{ title, description?, assigneeId?, dueDate? }`: creates a task, always
 *                         in `TODO`. No idempotency key.
 *   GET    /tasks/{id}    one task, with the `ETag` of its version.
 *   PATCH  /tasks/{id}    any of `{ title, description, status, assigneeId, dueDate }`, with
 *                         `If-Match`. An absent field keeps its value and `null` removes the
 *                         description, the assignee or the due date.
 *
 * What the backend judges before what, on a change (DefaultUpdateTaskUseCase), because it decides
 * which refusal a screen receives:
 *
 *   1. whether the project is there for the person, and whether their role allows the change;
 *   2. `409 project.archived`;
 *   3. `409 task.invalid_transition`: the state asked for does not follow the CURRENT one;
 *   4. `422` for an assignee who does not participate in the project, or is a leitor;
 *   5. `412 task.version_mismatch`: the version named is no longer the current one.
 *
 * So a change of state asked for on a task somebody else already moved may be refused by the
 * third and never reach the fifth. Both mean the same to the person (task-move.js).
 *
 * Every request goes through the scope of the organization on screen, and an identifier becomes
 * part of a path only after its form was checked (resource-path.js). Nothing here is repeated on
 * failure. Who may do what is decided by the backend on each request.
 */
import { withQuery } from '../../shared/api/http-client.js';
import { resourcePath } from '../../shared/api/resource-path.js';

/** @typedef {import('../../shared/api/organization-scope.js').OrganizationScope} OrganizationScope */

/** @typedef {'TODO' | 'IN_PROGRESS' | 'BLOCKED' | 'DONE' | 'CANCELED'} TaskStatus */

/**
 * @typedef {object} Task
 * @property {string} id identifier of the task
 * @property {string} projectId identifier of its project
 * @property {string} title what is to be done; data typed by a person, written as text
 * @property {string | null} description details, when somebody wrote them
 * @property {TaskStatus} status where the task is in its life cycle (task-view.js)
 * @property {string | null} assigneeId identifier of who does it; null for nobody
 * @property {string | null} dueDate day it is due, `AAAA-MM-DD`: a day of the calendar, with no
 *   hour and no time zone; null for none
 * @property {string} createdBy identifier of who created it
 * @property {string} createdAt instant it was created
 * @property {string} updatedAt instant of its last change
 */

/**
 * The parts of a task that a person writes in a form.
 *
 * @typedef {object} TaskDetails
 * @property {string} title
 * @property {string | null} description
 * @property {string | null} assigneeId
 * @property {string | null} dueDate
 */

/** The path of the tasks of a project. */
const tasksPath = (projectId) => `${resourcePath('/projects', projectId)}/tasks`;

/**
 * Reads one page of the tasks of a project, newest first.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {object} page
 * @param {TaskStatus | null} [page.status] only the tasks in this state; null for every state
 * @param {string | null} [page.assigneeId] only the tasks of this person; null for everybody's
 * @param {string | null} page.cursor position of the page; null for the first
 * @param {number} page.limit items per page
 * @param {AbortSignal} [page.signal] cancels the request when aborted
 * @returns {Promise<unknown>} `{ items: Task[], nextCursor }`, checked by the pager
 * @throws {import('../../shared/api/problem.js').ApiError} `404 project.not_found` when the
 *   project is no longer there for this person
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
 * Creates a task, in the first state of its life cycle.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {TaskDetails} details what the person wrote; null for what they left out
 * @returns {Promise<Task>} the task as stored
 * @throws {import('../../shared/api/problem.js').ApiError} `400` for a title, a description or a
 *   due date the API refuses, `422` for an assignee it does not accept, `409 project.archived`,
 *   `403` when the role does not create tasks
 */
export async function createTask(scope, projectId, details) {
  // What was left out is not sent: the creation takes values, and nothing means "none".
  const body = Object.fromEntries(Object.entries(details).filter(([, value]) => value !== null));
  return /** @type {Task} */ (await scope.request(tasksPath(projectId), { method: 'POST', body }));
}

/**
 * Reads one task with the tag of the version read.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {string} taskId identifier of the task, as the API answered it
 * @param {{ signal?: AbortSignal }} [options] `signal` cancels the request when aborted
 * @returns {Promise<{ value: Task, etag: string }>}
 * @throws {import('../../shared/api/problem.js').ApiError} `404 task.not_found`, `404
 *   project.not_found`
 */
export function readTask(scope, projectId, taskId, { signal } = {}) {
  return scope.requestVersioned(resourcePath(tasksPath(projectId), taskId), { signal });
}

/**
 * Changes a task, on the version the person saw.
 *
 * @param {OrganizationScope} scope the organization on screen
 * @param {string} projectId identifier of the project
 * @param {string} taskId identifier of the task, as the API answered it
 * @param {Partial<TaskDetails & { status: TaskStatus }>} changes only what changes; `null` removes
 *   the description, the assignee or the due date
 * @param {string} etag the tag of the version the change was made on, as it was received
 * @returns {Promise<{ value: Task, etag: string }>} the task as stored, with its new tag
 * @throws {import('../../shared/api/problem.js').ApiError} the refusals listed at the top of this
 *   module
 */
export function updateTask(scope, projectId, taskId, changes, etag) {
  return scope.requestVersioned(resourcePath(tasksPath(projectId), taskId), {
    method: 'PATCH',
    body: changes,
    ifMatch: etag,
  });
}
