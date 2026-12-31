/**
 * Os formulários de uma tarefa: a criação, e a edição de título, descrição, responsável e prazo.
 *
 * A situação não está em nenhum dos dois. Uma tarefa nasce em "A fazer", o que o backend decide, e
 * mudar a situação é uma decisão à parte (task-move.js): misturada em um formulário, salvar um
 * título corrigido poderia concluir uma tarefa.
 *
 * - A edição trabalha sobre uma versão, e o que acontece quando outra pessoa mudou a tarefa nesse
 *   meio tempo é igual ao de um projeto (edit-dialog.js): nada é sobrescrito em silêncio e nada do
 *   que foi digitado se perde.
 * - A criação não tem chave de idempotência na API. Quando a resposta se perde, a página não envia
 *   nada pela segunda vez: procura a tarefa no projeto e diz à pessoa o que encontrou, antes de ela
 *   decidir se cria de novo (unconfirmed-creation.js).
 */
import { ApiError } from '../../shared/api/problem.js';
import { openChangeDialog } from '../../shared/components/change-dialog.js';
import { openEditDialog } from '../../shared/components/edit-dialog.js';
import { textAreaField, textField } from '../../shared/components/fields.js';
import { isCancellation } from '../../shared/utils/cancellation.js';
import { formatCalendarDay } from '../../shared/utils/dates.js';
import { normalizeName as normalizeTitle } from '../../shared/utils/names.js';
import { assigneeField } from './assignee-field.js';
import { readAssignableMembers } from './project-people.js';
import {
  DESCRIPTION_MAX_LENGTH,
  descriptionProblem,
  normalizeDescription,
} from './project-view.js';
import {
  TASK_FIELDS_BY_CODE,
  TASK_MESSAGES,
  TITLE_MAX_LENGTH,
  taskStatusLabel,
  titleProblem,
} from './task-view.js';
import { createTask, listTasks, readTask, updateTask } from './tasks-api.js';
import { TASK_UNCONFIRMED, findOwnTaskTitled } from './unconfirmed-creation.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskDetails} TaskDetails */

/**
 * O que os formulários precisam da tela.
 *
 * @typedef {object} TaskFormContext
 * @property {import('../../shared/api/organization-scope.js').OrganizationScope} scope a
 *   organização na tela
 * @property {string} projectId identificador do projeto
 * @property {string} ownId identificador de quem entrou
 * @property {import('../../shared/api/people-directory.js').PeopleDirectory} directory os nomes das
 *   pessoas
 * @property {Pick<import('../../shared/components/organization-page-host.js').OrganizationPageHost,
 *   'refresh' | 'leavesPage'>} page o que o diálogo pede à página; `refresh` roda depois que o
 *   diálogo fechou
 * @property {(error: ApiError) => void} onRefused chamado com toda recusa, antes de a pessoa ser
 *   avisada
 */

/**
 * Monta os quatro campos de uma tarefa.
 *
 * @param {string} idPrefix prefixo dos identificadores, único na página
 * @param {TaskFormContext} context
 */
function taskFields(idPrefix, { ownId, directory }) {
  const title = textField({
    idPrefix,
    name: 'title',
    label: 'Título',
    help: `O que precisa ser feito. Até ${TITLE_MAX_LENGTH} caracteres.`,
    attrs: { maxlength: TITLE_MAX_LENGTH, autocomplete: 'off' },
  });
  const description = textAreaField({
    idPrefix,
    name: 'description',
    label: 'Descrição (opcional)',
    help: `Até ${DESCRIPTION_MAX_LENGTH} caracteres.`,
    attrs: { maxlength: DESCRIPTION_MAX_LENGTH },
  });
  const assignee = assigneeField({ idPrefix, nameOf: directory.nameOf, ownId });
  const dueDate = textField({
    idPrefix,
    name: 'dueDate',
    label: 'Prazo (opcional)',
    help: 'O último dia para concluir. Não há lembrete automático.',
    type: 'date',
    // Os anos que a API aceita: sem limite, o navegador deixa digitar seis algarismos.
    attrs: { required: false, min: '1000-01-01', max: '9999-12-31' },
  });

  /** Os valores dos campos, como a API os guarda. */
  const read = () => ({
    title: normalizeTitle(title.input.value),
    description: normalizeDescription(description.input.value),
    assigneeId: assignee.read(),
    dueDate: dueDate.input.value || null,
  });

  return {
    title,
    description,
    assignee,
    dueDate,
    read,
    /**
     * Conferências feitas antes do envio: nome do campo para mensagem.
     *
     * @returns {Record<string, string>}
     */
    problems() {
      const values = read();
      const found = Object.entries({
        title: titleProblem(values.title),
        description: descriptionProblem(values.description),
        // Meia data é lida como data nenhuma, e salvar apagaria a que a tarefa tinha.
        dueDate: dueDate.input.validity.badInput
          ? 'Complete a data, com dia, mês e ano, ou apague o campo.'
          : null,
      }).filter(([, problem]) => problem !== null);
      return /** @type {Record<string, string>} */ (Object.fromEntries(found));
    },
  };
}

/**
 * Oferece no formulário as pessoas a quem a tarefa pode ser atribuída, depois de lidas.
 *
 * @param {ReturnType<typeof assigneeField>} field
 * @param {TaskFormContext} context
 * @param {import('../../shared/components/dialog.js').OpenDialog} dialog o diálogo do formulário;
 *   fechá-lo abandona a leitura
 */
async function offerAssignees(field, { scope, projectId, directory, page }, dialog) {
  const closing = new AbortController();
  dialog.closed.then(() => closing.abort());
  const reading = readAssignableMembers(scope, projectId, closing.signal).then((members) => {
    // A lista de membros já traz os nomes: eles não são pedidos de novo.
    directory.learn(members);
    return members;
  });
  try {
    await field.fill(reading);
  } catch (error) {
    // O campo já diz que não há escolha a fazer. O que resta é a recusa que é notícia sobre a
    // página inteira.
    if (!isCancellation(error) && page.leavesPage(error)) {
      dialog.close();
    }
  }
}

/**
 * Abre o formulário que cria uma tarefa.
 *
 * @param {TaskFormContext} context
 * @param {(created: Task) => void} onCreated chamado com a tarefa como ficou gravada; o diálogo
 *   fecha sozinho
 * @returns {void}
 */
export function askTaskCreation(context, onCreated) {
  const fields = taskFields('new-task', context);
  const { dialog } = openChangeDialog({
    page: context.page,
    title: 'Nova tarefa',
    fields: [
      fields.title.group,
      fields.description.group,
      fields.assignee.group,
      fields.dueDate.group,
    ],
    submitLabel: 'Criar tarefa',
    initialFocus: fields.title.input,
    form: {
      validate: fields.problems,
      fieldsByCode: TASK_FIELDS_BY_CODE,
      messages: {
        ...TASK_MESSAGES,
        'project.archived': {
          title: 'Este projeto está arquivado',
          message: 'Um projeto arquivado não recebe tarefas novas. A tarefa não foi criada.',
        },
        'authorization.permission_denied': {
          title: 'Seu papel não permite criar tarefas',
          message:
            'A tarefa não foi criada. O seu papel, ou a sua participação neste projeto, pode ter mudado: atualize a página para ver o que você pode fazer agora.',
        },
      },
    },
    async send() {
      try {
        return await createTask(context.scope, context.projectId, fields.read());
      } catch (error) {
        if (error instanceof ApiError) {
          context.onRefused(error);
        }
        throw error;
      }
    },
    // Uma resposta perdida não é repetida: a tela procura a tarefa antes (unconfirmed-creation.js).
    findOutcome: (values, { signal }) =>
      findOwnTaskTitled(
        (first) => listTasks(context.scope, context.projectId, { ...first, signal }),
        { title: normalizeTitle(values.get('title')), ownId: context.ownId },
      ),
    unknownOutcome: TASK_UNCONFIRMED,
    onDone(created, { dialog: opened }) {
      onCreated(created);
      opened.close();
    },
  });
  void offerAssignees(fields.assignee, context, dialog);
}

/**
 * Os campos editáveis de uma tarefa como o formulário os lê de volta (edit-dialog.js explica por
 * que não são comparados crus).
 *
 * @param {Task} task a tarefa como a API a respondeu
 * @returns {TaskDetails}
 */
const editableOf = (task) => ({
  title: normalizeTitle(task.title),
  description: normalizeDescription(task.description),
  assigneeId: task.assigneeId ?? null,
  dueDate: task.dueDate ?? null,
});

/**
 * Abre o formulário que edita uma tarefa.
 *
 * @param {TaskFormContext} context
 * @param {{ value: Task, etag: string }} opened a versão de que a pessoa parte
 * @param {object} options
 * @param {boolean} options.pageIsStale se a página mostra uma versão mais antiga que `opened`
 * @param {() => void} options.onSaved chamado depois que a tarefa foi gravada; o diálogo fecha
 *   sozinho
 * @returns {void}
 */
export function openTaskEdition(context, opened, { pageIsStale, onSaved }) {
  const { scope, projectId } = context;
  const { id } = opened.value;
  const fields = taskFields('edit-task', context);
  const dialog = openEditDialog({
    page: context.page,
    title: 'Editar tarefa',
    subject: 'esta tarefa',
    fields: [
      {
        ...fields.title,
        name: 'title',
        currentLabel: 'Título atual',
        read: () => fields.read().title,
        show: (value) => (fields.title.input.value = value),
        describe: (value) => value,
      },
      {
        ...fields.description,
        name: 'description',
        currentLabel: 'Descrição atual',
        read: () => fields.read().description,
        show: (value) => (fields.description.input.value = value ?? ''),
        describe: (value) => value ?? 'Sem descrição',
      },
      { ...fields.assignee, name: 'assigneeId', currentLabel: 'Responsável atual' },
      {
        ...fields.dueDate,
        name: 'dueDate',
        currentLabel: 'Prazo atual',
        read: () => fields.read().dueDate,
        show: (value) => (fields.dueDate.input.value = value ?? ''),
        describe: (value) => formatCalendarDay(value) ?? 'Sem prazo',
      },
    ],
    opened,
    pageIsStale,
    editableOf,
    validate: fields.problems,
    unchanged: 'Nada foi alterado. Mude algum campo, ou cancele.',
    form: {
      fieldsByCode: TASK_FIELDS_BY_CODE,
      messages: {
        ...TASK_MESSAGES,
        'task.version_mismatch': {
          title: 'A tarefa mudou enquanto você editava',
          message:
            'Suas alterações ainda não foram salvas. Veja abaixo o que mudou antes de salvar.',
        },
      },
    },
    readCurrent: (options) => readTask(scope, projectId, id, options),
    save: (changes, etag) => updateTask(scope, projectId, id, changes, etag),
    otherChanges: (before, now) =>
      before.status === now.status
        ? null
        : `A situação da tarefa também mudou: agora é “${taskStatusLabel(now.status)}”.`,
    onRefused: context.onRefused,
    onSaved,
  });
  void offerAssignees(fields.assignee, context, dialog);
}
