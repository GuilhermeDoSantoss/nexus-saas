/**
 * The forms of a task: the creation and the edition of its title, description, assignee and due
 * date.
 *
 * The state is in neither. A task is born in "A fazer", which the backend decides, and a change
 * of state is a decision of its own (task-move.js): mixed in a form, saving a corrected title
 * could finish a task.
 *
 * - The edition works on a version, and what happens when somebody else changed the task in
 *   between is the same as for a project (edit-dialog.js): nothing is overwritten silently and
 *   nothing typed is lost.
 * - The creation has no idempotency key in the API. When its answer is lost the person is told
 *   that it is not known whether the task was created, the list is read again, and nothing is
 *   sent a second time by the page.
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
import { createTask, readTask, updateTask } from './tasks-api.js';

/** @typedef {import('./tasks-api.js').Task} Task */
/** @typedef {import('./tasks-api.js').TaskDetails} TaskDetails */

/**
 * What the forms need of the screen.
 *
 * @typedef {object} TaskFormContext
 * @property {import('../../shared/api/organization-scope.js').OrganizationScope} scope the
 *   organization on screen
 * @property {string} projectId identifier of the project
 * @property {string} ownId identifier of the signed-in person
 * @property {import('../../shared/api/people-directory.js').PeopleDirectory} directory the names of the people
 * @property {Pick<import('../../shared/components/organization-page-host.js').OrganizationPageHost, 'refresh' | 'leavesPage'>} page
 *   what the dialog asks of the page; `refresh` runs once the dialog closed
 * @property {(error: ApiError) => void} onRefused called with every refusal, before the person is
 *   told
 */

/**
 * Builds the four fields of a task.
 *
 * @param {string} idPrefix prefix of the identifiers, unique in the page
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
    // The years the API takes: without a limit the browser lets six digits be typed.
    attrs: { required: false, min: '1000-01-01', max: '9999-12-31' },
  });

  /** The values in the fields, as the API stores them. */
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
     * Checks made before sending: field name to message.
     *
     * @returns {Record<string, string>}
     */
    problems() {
      const values = read();
      const found = Object.entries({
        title: titleProblem(values.title),
        description: descriptionProblem(values.description),
        // Half a date reads as no date at all, and saving would remove the one the task had.
        dueDate: dueDate.input.validity.badInput
          ? 'Complete a data, com dia, mês e ano, ou apague o campo.'
          : null,
      }).filter(([, problem]) => problem !== null);
      return /** @type {Record<string, string>} */ (Object.fromEntries(found));
    },
  };
}

/**
 * Offers in the form the people who may be assigned the task, once they are read.
 *
 * @param {ReturnType<typeof assigneeField>} field
 * @param {TaskFormContext} context
 * @param {import('../../shared/components/dialog.js').OpenDialog} dialog the dialog of the form;
 *   closing it drops the read
 */
async function offerAssignees(field, { scope, projectId, directory, page }, dialog) {
  const closing = new AbortController();
  dialog.closed.then(() => closing.abort());
  const reading = readAssignableMembers(scope, projectId, closing.signal).then((members) => {
    // The list of members brings the names: they are not asked for again.
    directory.learn(members);
    return members;
  });
  try {
    await field.fill(reading);
  } catch (error) {
    // The field already says that there is no choice to make. What is left is the refusal that is
    // news about the whole page.
    if (!isCancellation(error) && page.leavesPage(error)) {
      dialog.close();
    }
  }
}

/**
 * Opens the form that creates a task.
 *
 * @param {TaskFormContext} context
 * @param {(created: Task) => void} onCreated called with the task as stored; the dialog closes
 *   by itself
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
    onDone(created, { dialog: opened }) {
      onCreated(created);
      opened.close();
    },
  });
  void offerAssignees(fields.assignee, context, dialog);
}

/**
 * The editable fields of a task as the form reads them back (edit-dialog.js explains why they are
 * not compared raw).
 *
 * @param {Task} task the task as the API answered it
 * @returns {TaskDetails}
 */
const editableOf = (task) => ({
  title: normalizeTitle(task.title),
  description: normalizeDescription(task.description),
  assigneeId: task.assigneeId ?? null,
  dueDate: task.dueDate ?? null,
});

/**
 * Opens the form that edits a task.
 *
 * @param {TaskFormContext} context
 * @param {{ value: Task, etag: string }} opened the version the person starts from
 * @param {object} options
 * @param {boolean} options.pageIsStale whether the page shows an older version than `opened`
 * @param {() => void} options.onSaved called once the task was stored; the dialog closes by itself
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
    readCurrent: () => readTask(scope, projectId, id),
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
