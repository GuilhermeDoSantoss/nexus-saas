/**
 * The change of state of a task: asked for by a button or by dropping a card, on the page or
 * inside the dialog of the task.
 *
 * A change of state names the version the person saw, like any other. An item of a list carries
 * no version, so a change asked for there reads the task first, and that read is also where it is
 * found out that somebody else moved it: a task that is not in the state shown on screen is not
 * changed. Otherwise two people working on the same board could each move the same card and the
 * second would undo the first without either seeing it.
 *
 * What a change of state sends is the state and nothing else: it can never overwrite the title,
 * the assignee or anything another person edited at the same time.
 */
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { isSuperseded, taskStatusLabel } from './task-view.js';
import { readTask, updateTask } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * @typedef {object} MoveOutcome
 * @property {boolean} moved whether the change was made; false when the task was no longer as the
 *   person saw it, and nothing was changed
 * @property {Task} value the task as it is now
 * @property {string} etag the tag of that version
 */

/**
 * Asks for a change of state. Never repeats it: when the task had changed, what it is now is
 * handed back, and the person decides again.
 *
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} scope the
 *   organization on screen
 * @param {string} projectId identifier of the project
 * @param {object} change
 * @param {Pick<Task, 'id' | 'status'>} change.task the task as the person saw it
 * @param {string | null} [change.etag] the tag of the version they saw, when it is known; without
 *   it the task is read first and its state compared with the one they saw
 * @param {TaskStatus} change.to the state asked for
 * @returns {Promise<MoveOutcome>}
 * @throws {import('../../shared/api/problem.js').ApiError} every refusal that is not about the
 *   task having changed
 */
export async function moveTask(scope, projectId, { task, etag = null, to }) {
  let version = etag;
  if (version === null) {
    const read = await readTask(scope, projectId, task.id);
    if (read.value.status !== task.status) {
      return { moved: false, ...read };
    }
    version = read.etag;
  }
  try {
    const saved = await updateTask(scope, projectId, task.id, { status: to }, version);
    return { moved: true, ...saved };
  } catch (error) {
    if (!isSuperseded(error)) {
      throw error;
    }
    return { moved: false, ...(await readTask(scope, projectId, task.id)) };
  }
}

/**
 * What to tell the person whose change was not made because the task had changed.
 *
 * When the task is already in the state asked for, nobody is named: it may have been this same
 * person, in another tab or through a request whose answer never arrived.
 *
 * @param {Pick<Task, 'status'>} seen the task as the person saw it
 * @param {Pick<Task, 'status'>} current the task as it is now
 * @param {TaskStatus} to the state they asked for
 * @returns {{ title: string, message: string, variant: 'info' | 'danger' }}
 */
export function describeSuperseded(seen, current, to) {
  if (current.status === to) {
    return {
      variant: 'info',
      title: 'Não havia nada a mudar',
      message: `A situação da tarefa já é “${taskStatusLabel(to)}”.`,
    };
  }
  const title = 'A tarefa mudou antes do seu pedido';
  return {
    variant: 'danger',
    title,
    message:
      current.status === seen.status
        ? 'Outra pessoa alterou esta tarefa. A situação não foi mudada: confira a versão atual e peça de novo se ainda fizer sentido.'
        : `Outra pessoa alterou esta tarefa, e a situação agora é “${taskStatusLabel(current.status)}”. O que você pediu não foi aplicado.`,
  };
}

/**
 * The question asked before a task is cancelled, the one change of state there is no way back
 * from.
 *
 * @param {Pick<Task, 'title'>} task
 */
export const cancellationQuestion = ({ title }) => ({
  title: `Cancelar a tarefa ${title}?`,
  message:
    'Uma tarefa cancelada continua no projeto, para consulta, e não pode ser retomada. Para voltar a este trabalho será preciso criar outra tarefa.',
  confirmLabel: 'Cancelar tarefa',
  cancelLabel: 'Voltar',
});

/**
 * Asks the person to confirm a change of state, when it needs a confirmation.
 *
 * @param {Pick<Task, 'title'>} task
 * @param {TaskStatus} to the state asked for
 * @returns {Promise<boolean>} whether to go on
 */
export async function confirmMove(task, to) {
  return to !== 'CANCELED' || confirmAction({ ...cancellationQuestion(task), destructive: true });
}
