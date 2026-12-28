/**
 * The names of the states of a task, in the person's language.
 *
 * The API names a state by its code (`IN_PROGRESS`). A screen never shows the code. The names are
 * written here, once, because two features say them: the tasks of a project (task-view.js, which
 * also knows the changes each state allows) and the indicators of the organization.
 */

/** @typedef {'TODO' | 'IN_PROGRESS' | 'BLOCKED' | 'DONE' | 'CANCELED'} TaskStatusCode */

/**
 * `label` names the state of one task; `plural`, the group of the tasks in it.
 *
 * In the order a task goes through them, which is the order of the columns of a board. The bar of
 * the indicators has an order of its own, chosen so that neighbouring colors are told apart.
 *
 * @type {Record<TaskStatusCode, { label: string, plural: string }>}
 */
export const TASK_STATUS_NAMES = {
  TODO: { label: 'A fazer', plural: 'A fazer' },
  IN_PROGRESS: { label: 'Em andamento', plural: 'Em andamento' },
  BLOCKED: { label: 'Bloqueada', plural: 'Bloqueadas' },
  DONE: { label: 'Concluída', plural: 'Concluídas' },
  CANCELED: { label: 'Cancelada', plural: 'Canceladas' },
};
