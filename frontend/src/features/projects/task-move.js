/**
 * A mudança de situação de uma tarefa: pedida por um botão ou ao soltar um cartão, na página ou
 * dentro do diálogo da tarefa.
 *
 * Uma mudança de situação diz qual versão a pessoa viu, como qualquer outra. O item de uma lista
 * não traz versão; por isso uma mudança pedida ali lê a tarefa antes, e essa leitura também é onde
 * se descobre que outra pessoa a moveu: uma tarefa que não está na situação mostrada na tela não é
 * alterada. Sem isso, duas pessoas no mesmo quadro poderiam mover o mesmo cartão, e a segunda
 * desfaria a primeira sem que nenhuma visse.
 *
 * O que uma mudança de situação envia é a situação e nada mais: ela nunca sobrescreve o título, o
 * responsável ou qualquer coisa que outra pessoa tenha editado ao mesmo tempo.
 *
 * Quando a resposta se perde, a tarefa é lida: se já está na situação pedida, a mudança conta como
 * feita. Nada é enviado de novo, e repetir é seguro, porque o pedido nomeia a versão.
 */
import { isOutcomeUnknown, readRealState } from '../../shared/api/unknown-outcome.js';
import { confirmAction } from '../../shared/components/confirm-dialog.js';
import { isSuperseded, taskStatusLabel } from './task-view.js';
import { readTask, updateTask } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/**
 * @typedef {object} MoveOutcome
 * @property {boolean} moved se a mudança foi feita; false quando a tarefa não estava mais como a
 *   pessoa a viu, e nada foi alterado por este pedido
 * @property {Task} value a tarefa como está agora
 * @property {string} etag a etiqueta dessa versão
 */

/**
 * Pede uma mudança de situação. Nunca a repete: quando a tarefa tinha mudado, o que ela é agora é
 * devolvido, e a pessoa decide de novo.
 *
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} scope a organização
 *   na tela
 * @param {string} projectId identificador do projeto
 * @param {object} change
 * @param {Pick<Task, 'id' | 'status'>} change.task a tarefa como a pessoa a viu
 * @param {string | null} [change.etag] a etiqueta da versão que ela viu, quando conhecida; sem ela
 *   a tarefa é lida antes, e a situação, comparada com a que ela viu
 * @param {TaskStatus} change.to a situação pedida
 * @returns {Promise<MoveOutcome>}
 * @throws {import('../../shared/api/problem.js').ApiError} toda recusa que não é sobre a tarefa ter
 *   mudado, e a falha original quando a resposta se perdeu e a leitura não mostrou a mudança feita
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
    if (isOutcomeUnknown(error)) {
      const made = await findMade(scope, projectId, task.id, to);
      if (made !== null) {
        return made;
      }
    }
    if (!isSuperseded(error)) {
      throw error;
    }
    return { moved: false, ...(await readTask(scope, projectId, task.id)) };
  }
}

/**
 * Procura na tarefa, como está agora, a mudança cuja resposta se perdeu.
 *
 * Uma leitura que falha não vira erro novo: o que a pessoa precisa saber é que a mudança está em
 * dúvida, e isso quem diz é a falha original.
 *
 * @returns {Promise<MoveOutcome | null>} null quando a mudança não foi encontrada feita
 */
async function findMade(scope, projectId, taskId, to) {
  try {
    const read = await readRealState((signal) => readTask(scope, projectId, taskId, { signal }));
    return read.value.status === to ? { moved: true, ...read } : null;
  } catch {
    return null;
  }
}

/**
 * O que dizer à pessoa cuja mudança não foi feita porque a tarefa tinha mudado.
 *
 * Ninguém é nomeado como autor da mudança: pode ter sido esta mesma pessoa, em outra aba ou por um
 * pedido cuja resposta nunca chegou, e a tarefa não diz quem a mudou.
 *
 * @param {Pick<Task, 'status'>} seen a tarefa como a pessoa a viu
 * @param {Pick<Task, 'status'>} current a tarefa como está agora
 * @param {TaskStatus} to a situação que ela pediu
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
        ? 'A versão atual não é mais a que você viu. A situação continua a mesma: confira a tarefa e peça de novo se ainda fizer sentido.'
        : `A situação agora é “${taskStatusLabel(current.status)}”, e o que você pediu não foi aplicado. Confira a tarefa antes de pedir de novo.`,
  };
}

/**
 * A pergunta feita antes de cancelar uma tarefa, a única mudança de situação sem volta.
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
 * Pede à pessoa que confirme uma mudança de situação, quando ela precisa de confirmação.
 *
 * @param {Pick<Task, 'title'>} task
 * @param {TaskStatus} to a situação pedida
 * @returns {Promise<boolean>} se é para seguir
 */
export async function confirmMove(task, to) {
  return to !== 'CANCELED' || confirmAction({ ...cancellationQuestion(task), destructive: true });
}
