/**
 * Os nomes das situações de uma tarefa, na língua da pessoa.
 *
 * A API nomeia uma situação pelo código (`IN_PROGRESS`). Uma tela nunca mostra o código. Os nomes
 * são escritos aqui, uma vez, porque duas funcionalidades os dizem: as tarefas de um projeto
 * (task-view.js, que também sabe as mudanças que cada situação permite) e os indicadores da
 * organização.
 */

/** @typedef {'TODO' | 'IN_PROGRESS' | 'BLOCKED' | 'DONE' | 'CANCELED'} TaskStatusCode */

/**
 * `label` nomeia a situação de uma tarefa; `plural`, o grupo das tarefas que estão nela.
 *
 * Na ordem em que uma tarefa passa por elas, que é a ordem das colunas de um quadro. A barra dos
 * indicadores tem uma ordem própria, escolhida para que cores vizinhas se distingam.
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
