/**
 * O que as partes da tela de tarefas compartilham: como uma situação é escrita, que mudanças são
 * oferecidas a partir de cada uma, o que conta como atraso, e os textos das recusas.
 *
 * O ciclo de vida é o que o backend aplica (TaskStatus, docs/architecture/TASKS.md, seção 2),
 * copiado aqui para a tela: um botão que só pode ser recusado não é oferecido. O backend julga toda
 * mudança de novo, sobre a situação que a tarefa tem naquele momento.
 *
 *   A fazer        começa, ou é cancelada
 *   Em andamento   é concluída, bloqueada, devolvida para "A fazer", ou cancelada
 *   Bloqueada      é retomada, concluída, ou cancelada
 *   Concluída      é reaberta, e nada mais
 *   Cancelada      acabou: nada sai dela
 */
import { ApiError } from '../../shared/api/problem.js';
import { today } from '../../shared/utils/dates.js';
import { el } from '../../shared/utils/dom.js';
import { TASK_STATUS_NAMES } from '../../shared/utils/task-statuses.js';
import { DESCRIPTION_MAX_LENGTH, PROJECT_MESSAGES } from './project-view.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskStatus} TaskStatus */

/** O título mais longo que a API aceita (openapi/nexus-api.yaml). */
export const TITLE_MAX_LENGTH = 150;

/**
 * Uma mudança de situação que a pessoa pode pedir.
 *
 * @typedef {object} TaskMove
 * @property {TaskStatus} to a situação a que ela leva
 * @property {string} label as palavras do botão
 * @property {string} done o que se diz depois que ela foi feita
 */

/**
 * As situações, na ordem em que uma tarefa passa por elas, que é a ordem das colunas. Os nomes são
 * compartilhados com os indicadores da organização (task-statuses.js).
 *
 * `moves` são as mudanças oferecidas a partir da situação. A primeira é a que a pessoa mais costuma
 * querer em seguida, e é a que o item de uma tarefa mostra sem abri-la.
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

/** As situações, com os nomes da API, na ordem das colunas. */
export const TASK_STATUS_CODES = /** @type {TaskStatus[]} */ (Object.keys(STATUSES));

/** As situações em que o trabalho não acabou: aquelas em que um prazo pode ser perdido. */
const OPEN_STATUSES = new Set(['TODO', 'IN_PROGRESS', 'BLOCKED']);

/**
 * Diz se um valor é uma situação que a interface conhece.
 *
 * @param {unknown} status
 * @returns {status is TaskStatus}
 */
export function isTaskStatus(status) {
  return typeof status === 'string' && Object.hasOwn(STATUSES, status);
}

/**
 * O nome de uma situação: "Em andamento".
 *
 * @param {unknown} status a situação, com o nome da API
 * @returns {string} de uma situação que esta versão da interface não conhece se diz que é
 *   desconhecida, e nenhuma mudança é oferecida a partir dela
 */
export function taskStatusLabel(status) {
  return isTaskStatus(status) ? STATUSES[status].label : 'Situação desconhecida';
}

/**
 * O nome do grupo das tarefas em uma situação: "Concluídas".
 *
 * @param {TaskStatus} status
 * @returns {string}
 */
export function taskStatusPlural(status) {
  return STATUSES[status].plural;
}

/**
 * Um selo com a situação de uma tarefa, em palavras e nunca só pela cor.
 *
 * @param {unknown} status a situação, com o nome da API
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
 * As mudanças de situação que o ciclo de vida permite a partir de uma.
 *
 * @param {unknown} status a situação, com o nome da API
 * @returns {TaskMove[]} o próximo passo habitual primeiro; vazio para uma situação da qual nada sai
 */
export function movesFrom(status) {
  return isTaskStatus(status) ? STATUSES[status].moves : [];
}

/**
 * Diz se uma tarefa perdeu o prazo: o dia passou e o trabalho não acabou.
 *
 * A API não diz isso: o prazo é um dia do calendário, e que dia é hoje depende de onde a pessoa
 * está. Uma tarefa não está atrasada no dia em que vence.
 *
 * @param {Pick<Task, 'status' | 'dueDate'>} task
 * @param {string} [day] o dia com que comparar, `AAAA-MM-DD`; por padrão, hoje
 * @returns {boolean}
 */
export function isOverdue({ status, dueDate }, day = today()) {
  return typeof dueDate === 'string' && OPEN_STATUSES.has(status) && dueDate < day;
}

/** A marca de uma tarefa que perdeu o prazo. */
export const overdueBadge = () =>
  el('span', { className: 'badge nx-badge nx-badge--danger', text: 'Atrasada' });

/**
 * Confere um título antes de ele ser enviado, para responder na hora.
 *
 * @param {string} title o título, já normalizado
 * @returns {string | null} o que dizer à pessoa, ou null quando o título pode ser enviado
 */
export function titleProblem(title) {
  if (title === '') {
    return 'Informe o título da tarefa.';
  }
  // Contado em caracteres como a pessoa os vê, que é como a API conta.
  if (Array.from(title).length > TITLE_MAX_LENGTH) {
    return `O título pode ter até ${TITLE_MAX_LENGTH} caracteres.`;
  }
  return null;
}

/**
 * Os campos de uma tarefa que a API pode recusar por código, e o que dizer à pessoa sobre cada um.
 */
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
 * Textos das recusas de uma mudança em uma tarefa, por código de erro. Cada um aparece em um aviso
 * sobre a página ou dentro de um diálogo, e tem de ser verdadeiro nos dois.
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
  // Uma mudança de situação só encontra este ao reabrir: a situação enviada é o único campo, e o
  // responsável é julgado de novo quando o trabalho recomeça.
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
 * Diz se uma mudança foi recusada porque a tarefa não está mais como a pessoa a viu.
 *
 * Duas recusas dizem isso. O `412` compara a versão, e é julgado por último. Antes dele, o backend
 * julga a mudança contra a situação que a tarefa tem agora: "bloquear" pedido em uma tarefa que
 * outra pessoa acabou de concluir é recusado como mudança que o ciclo de vida não permite, embora o
 * que aconteceu tenha sido a tarefa andar.
 *
 * @param {unknown} error o que a requisição lançou
 * @returns {boolean}
 */
export function isSuperseded(error) {
  return (
    error instanceof ApiError && (error.status === 412 || error.code === 'task.invalid_transition')
  );
}
