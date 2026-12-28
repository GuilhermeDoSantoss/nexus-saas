/**
 * What the parts of the tasks screen share: how a state is written, which changes of state are
 * offered from each one, what counts as late, and the texts of the refusals.
 *
 * The life cycle is the one the backend applies (TaskStatus, docs/architecture/TASKS.md, section
 * 2), copied here for the screen: a button that can only be refused is not offered. The backend
 * judges every change again, on the state the task has at that moment.
 *
 *   A fazer        starts, or is cancelled
 *   Em andamento   is finished, blocked, sent back to "A fazer", or cancelled
 *   Bloqueada      is resumed, finished, or cancelled
 *   Concluída      is reopened, and nothing else
 *   Cancelada      is over: nothing leaves it
 */
import { ApiError } from '../../shared/api/problem.js';
import { today } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { TASK_STATUS_NAMES } from '../../shared/utils/task-statuses.js';
import { DESCRIPTION_MAX_LENGTH, PROJECT_MESSAGES } from './project-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** The longest title the API accepts (openapi/nexus-api.yaml). */
export const TITLE_MAX_LENGTH = 150;

/**
 * A change of state a person may ask for.
 *
 * @typedef {object} TaskMove
 * @property {TaskStatus} to the state it leads to
 * @property {string} label the words of the button
 * @property {string} done what is said once it was made
 */

/**
 * The states, in the order a task goes through them, which is the order of the columns. Their
 * names are shared with the indicators of the organization (task-statuses.js).
 *
 * `moves` are the changes offered from the state. The first is the one a person most often wants
 * next, and is the one the entry of a task shows without opening it.
 *
 * @type {Record<TaskStatus, { label: string, plural: string, badge: string, moves: TaskMove[] }>}
 */
const STATUSES = {
  TODO: {
    ...TASK_STATUS_NAMES.TODO,
    badge: '',
    moves: [
      { to: 'IN_PROGRESS', label: 'Iniciar', done: 'Tarefa iniciada' },
      { to: 'CANCELED', label: 'Cancelar tarefa', done: 'Tarefa cancelada' },
    ],
  },
  IN_PROGRESS: {
    ...TASK_STATUS_NAMES.IN_PROGRESS,
    badge: 'nx-badge--primary',
    moves: [
      { to: 'DONE', label: 'Concluir', done: 'Tarefa concluída' },
      { to: 'BLOCKED', label: 'Bloquear', done: 'Tarefa bloqueada' },
      { to: 'TODO', label: 'Voltar para A fazer', done: 'Tarefa de volta em A fazer' },
      { to: 'CANCELED', label: 'Cancelar tarefa', done: 'Tarefa cancelada' },
    ],
  },
  BLOCKED: {
    ...TASK_STATUS_NAMES.BLOCKED,
    badge: 'nx-badge--warning',
    moves: [
      { to: 'IN_PROGRESS', label: 'Retomar', done: 'Tarefa retomada' },
      { to: 'DONE', label: 'Concluir', done: 'Tarefa concluída' },
      { to: 'CANCELED', label: 'Cancelar tarefa', done: 'Tarefa cancelada' },
    ],
  },
  DONE: {
    ...TASK_STATUS_NAMES.DONE,
    badge: 'nx-badge--success',
    moves: [{ to: 'IN_PROGRESS', label: 'Reabrir', done: 'Tarefa reaberta' }],
  },
  CANCELED: { ...TASK_STATUS_NAMES.CANCELED, badge: '', moves: [] },
};

/** The states, as the API names them, in the order of the columns. */
export const TASK_STATUS_CODES = /** @type {TaskStatus[]} */ (Object.keys(STATUSES));

/** The states in which the work is not over: the ones in which a due date can be missed. */
const OPEN_STATUSES = new Set(['TODO', 'IN_PROGRESS', 'BLOCKED']);

/**
 * Whether a value is a state the interface knows.
 *
 * @param {unknown} status
 * @returns {status is TaskStatus}
 */
export function isTaskStatus(status) {
  return typeof status === 'string' && Object.hasOwn(STATUSES, status);
}

/**
 * The name of a state: "Em andamento".
 *
 * @param {unknown} status the state as the API names it
 * @returns {string} a state this version of the interface does not know is said to be unknown,
 *   and no change is offered from it
 */
export function taskStatusLabel(status) {
  return isTaskStatus(status) ? STATUSES[status].label : 'Situação desconhecida';
}

/**
 * The name of the group of the tasks in a state: "Concluídas".
 *
 * @param {TaskStatus} status
 * @returns {string}
 */
export function taskStatusPlural(status) {
  return STATUSES[status].plural;
}

/**
 * A badge with the state of a task, in words and never by colour alone.
 *
 * @param {unknown} status the state as the API names it
 * @returns {HTMLElement}
 */
export function taskStatusBadge(status) {
  const variant = isTaskStatus(status) ? STATUSES[status].badge : '';
  return el('span', {
    className: `badge nx-badge${variant ? ` ${variant}` : ''}`,
    text: taskStatusLabel(status),
  });
}

/**
 * The changes of state the life cycle allows from a state.
 *
 * @param {unknown} status the state as the API names it
 * @returns {TaskMove[]} the usual next step first; empty for a state nothing leaves
 */
export function movesFrom(status) {
  return isTaskStatus(status) ? STATUSES[status].moves : [];
}

/**
 * Whether a task missed its due date: the day has passed and the work is not over.
 *
 * The API does not say it: the due date is a day of the calendar, and which day is today depends
 * on where the person is. A task is not late on the day it is due.
 *
 * @param {Pick<Task, 'status' | 'dueDate'>} task
 * @param {string} [day] the day to compare with, `AAAA-MM-DD`; defaults to today
 * @returns {boolean}
 */
export function isOverdue({ status, dueDate }, day = today()) {
  return typeof dueDate === 'string' && OPEN_STATUSES.has(status) && dueDate < day;
}

/** The mark of a task that missed its due date. */
export const overdueBadge = () =>
  el('span', { className: 'badge nx-badge nx-badge--danger', text: 'Atrasada' });

/**
 * Checks a title before it is sent, for an immediate answer.
 *
 * @param {string} title the title, already normalized
 * @returns {string | null} what to tell the person, or null when the title can be sent
 */
export function titleProblem(title) {
  if (title === '') {
    return 'Informe o título da tarefa.';
  }
  // Counted in characters as a person sees them, as the API counts them.
  if (Array.from(title).length > TITLE_MAX_LENGTH) {
    return `O título pode ter até ${TITLE_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/** The fields of a task the API may refuse by code, and what to tell the person about each. */
export const TASK_FIELDS_BY_CODE = {
  'task.invalid_title': {
    field: 'title',
    message: `Use um título de 1 a ${TITLE_MAX_LENGTH} caracteres, em uma só linha e sem caracteres de controle.`,
  },
  'task.invalid_description': {
    field: 'description',
    message: `Use uma descrição de até ${DESCRIPTION_MAX_LENGTH} caracteres, sem tabulações nem outros caracteres de controle.`,
  },
  'task.invalid_due_date': {
    field: 'dueDate',
    message: 'Informe uma data do calendário, com o ano em quatro dígitos.',
  },
  'task.assignee_not_participant': {
    field: 'assigneeId',
    message: 'Esta pessoa não participa mais deste projeto. Escolha outra, ou ninguém.',
  },
  'task.assignee_not_eligible': {
    field: 'assigneeId',
    message:
      'Esta pessoa tem o papel de leitor, que não recebe tarefas. Escolha outra, ou ninguém.',
  },
};

/**
 * Texts for the refusals of a change to a task, by error code. Each is shown in a notice over the
 * page or inside a dialog and has to be true in both.
 */
export const TASK_MESSAGES = {
  'project.archived': {
    ...PROJECT_MESSAGES['project.archived'],
    message:
      'Um projeto arquivado fica só para consulta, e as tarefas dele também. Nada foi alterado.',
  },
  'task.not_found': {
    title: 'Não encontramos esta tarefa',
    message: 'Ela não está entre as tarefas deste projeto. Nada foi alterado.',
  },
  // A change of state meets this one only on reopening: the state sent is the only field, and the
  // assignee is judged again when the work resumes.
  'task.assignee_not_eligible': {
    title: 'O responsável não pode receber esta tarefa de volta',
    message:
      'A pessoa responsável tem hoje o papel de leitor, que não recebe tarefas. Nada foi alterado: antes de reabrir, a tarefa precisa de outro responsável, ou de nenhum.',
  },
  'authorization.permission_denied': {
    title: 'Seu papel não permite esta alteração',
    message:
      'Nada foi alterado. O seu papel, a sua participação neste projeto ou a atribuição da tarefa pode ter mudado: atualize a página para ver o que você pode fazer agora.',
  },
};

/**
 * Whether a change was refused because the task is no longer as the person saw it.
 *
 * Two refusals say it. `412` compares the version, and is judged last. Before it, the backend
 * judges the change of state against the state the task has now: "bloquear" asked for on a task
 * somebody else has just finished is refused as a change the life cycle does not allow, although
 * what happened is that the task moved.
 *
 * @param {unknown} error what the request threw
 * @returns {boolean}
 */
export function isSuperseded(error) {
  return (
    error instanceof ApiError && (error.status === 412 || error.code === 'task.invalid_transition')
  );
}
