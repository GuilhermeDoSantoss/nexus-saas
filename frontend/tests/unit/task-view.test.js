/**
 * As regras da tela de tarefas que não precisam de página: que mudanças de situação são oferecidas
 * a partir de cada uma, o que conta como atrasado, e que recusas querem dizer que a tarefa mudou
 * antes.
 *
 * O ciclo de vida é uma cópia, para a tela, do que o backend aplica (docs/architecture/TASKS.md,
 * seção 2). A tabela abaixo é esse ciclo escrito por inteiro: uma mudança em um passo de
 * task-view.js reprova aqui pelo nome.
 */
import { describe, expect, it } from 'vitest';
import { ApiError } from '../../src/shared/api/problem.js';
import {
  TASK_FIELDS_BY_CODE,
  TASK_MESSAGES,
  TASK_STATUS_CODES,
  TITLE_MAX_LENGTH,
  isOverdue,
  isSuperseded,
  isTaskStatus,
  movesFrom,
  taskStatusBadge,
  taskStatusLabel,
  taskStatusPlural,
  titleProblem,
} from '../../src/features/projects/task-view.js';

/** Todo par de situações que o backend aceita, e nenhum outro. */
const TRANSITIONS = {
  TODO: ['IN_PROGRESS', 'CANCELED'],
  IN_PROGRESS: ['TODO', 'BLOCKED', 'DONE', 'CANCELED'],
  BLOCKED: ['IN_PROGRESS', 'DONE', 'CANCELED'],
  DONE: ['IN_PROGRESS'],
  CANCELED: [],
};

const NOT_A_STATE = ['todo', 'ARCHIVED', '', 'constructor', null, undefined, 7, {}];

describe('the states', () => {
  it('are the five of the contract, in the order of the columns', () => {
    expect(TASK_STATUS_CODES).toEqual(['TODO', 'IN_PROGRESS', 'BLOCKED', 'DONE', 'CANCELED']);
  });

  it.each([
    ['TODO', 'A fazer', 'A fazer'],
    ['IN_PROGRESS', 'Em andamento', 'Em andamento'],
    ['BLOCKED', 'Bloqueada', 'Bloqueadas'],
    ['DONE', 'Concluída', 'Concluídas'],
    ['CANCELED', 'Cancelada', 'Canceladas'],
  ])('%s is written "%s", and its column "%s"', (status, label, plural) => {
    expect(taskStatusLabel(status)).toBe(label);
    expect(taskStatusPlural(status)).toBe(plural);
    expect(taskStatusBadge(status).textContent).toBe(label);
  });

  it.each(NOT_A_STATE)('%j is no state: it is said to be unknown and offers nothing', (status) => {
    expect(isTaskStatus(status)).toBe(false);
    expect(taskStatusLabel(status)).toBe('Situação desconhecida');
    expect(taskStatusBadge(status).textContent).toBe('Situação desconhecida');
    expect(movesFrom(status)).toEqual([]);
  });
});

describe('movesFrom', () => {
  it.each(TASK_STATUS_CODES)(
    'offers from %s every change the life cycle allows, and no other',
    (status) => {
      expect(
        movesFrom(status)
          .map(({ to }) => to)
          .sort(),
      ).toEqual([...TRANSITIONS[status]].sort());
    },
  );

  it.each([
    ['TODO', 'Iniciar'],
    ['IN_PROGRESS', 'Concluir'],
    ['BLOCKED', 'Retomar'],
    ['DONE', 'Reabrir'],
  ])('puts the usual next step from %s first: "%s"', (status, label) => {
    expect(movesFrom(status)[0].label).toBe(label);
  });

  it('names each change of a state so that no two buttons read the same', () => {
    for (const status of TASK_STATUS_CODES) {
      const labels = movesFrom(status).map(({ label }) => label);
      expect(new Set(labels).size).toBe(labels.length);
    }
  });
});

describe('isOverdue', () => {
  const TODAY = '2027-01-20';

  it.each([
    ['the day before', '2027-01-19', true],
    ['the very day', '2027-01-20', false],
    ['the day after', '2027-01-21', false],
    ['a day of another year', '2026-12-31', true],
  ])('of an open task due on %s is %s', (_, dueDate, late) => {
    for (const status of ['TODO', 'IN_PROGRESS', 'BLOCKED']) {
      expect(isOverdue({ status, dueDate }, TODAY)).toBe(late);
    }
  });

  it.each(['DONE', 'CANCELED'])(
    'is never said of a task that is %s: the work is over',
    (status) => {
      expect(isOverdue({ status, dueDate: '2020-01-01' }, TODAY)).toBe(false);
    },
  );

  it('is never said of a task without a due date', () => {
    expect(isOverdue({ status: 'TODO', dueDate: null }, TODAY)).toBe(false);
  });

  it('compares with today when no day is given', () => {
    expect(isOverdue({ status: 'TODO', dueDate: '1999-12-31' })).toBe(true);
    expect(isOverdue({ status: 'TODO', dueDate: '9999-12-31' })).toBe(false);
  });
});

describe('titleProblem', () => {
  it('asks for a title', () => {
    expect(titleProblem('')).toBe('Informe o título da tarefa.');
  });

  it('counts characters as a person sees them, as the API does', () => {
    expect(titleProblem('🙂'.repeat(TITLE_MAX_LENGTH))).toBeNull();
    expect(titleProblem('a'.repeat(TITLE_MAX_LENGTH + 1))).toBe(
      'O título pode ter até 150 caracteres.',
    );
  });
});

describe('isSuperseded', () => {
  const refusal = (status, code) => new ApiError({ status, code, write: true });

  it.each([
    [412, 'task.version_mismatch'],
    // Julgado antes da versão, contra a situação que a tarefa tem agora.
    [409, 'task.invalid_transition'],
  ])('is said of %i %s', (status, code) => {
    expect(isSuperseded(refusal(status, code))).toBe(true);
  });

  it.each([
    [409, 'project.archived'],
    [422, 'task.assignee_not_eligible'],
    [403, 'authorization.permission_denied'],
    [404, 'task.not_found'],
    [428, 'request.precondition_required'],
    [503, 'platform.dependency_unavailable'],
  ])('is not said of %i %s, which is another matter', (status, code) => {
    expect(isSuperseded(refusal(status, code))).toBe(false);
  });

  it('is not said of an error that is not of the API', () => {
    expect(isSuperseded(new Error('412'))).toBe(false);
  });
});

describe('the texts of the refusals', () => {
  it('has one next to a field for every code the API answers about a field', () => {
    expect(Object.entries(TASK_FIELDS_BY_CODE).map(([code, { field }]) => [code, field])).toEqual([
      ['task.invalid_title', 'title'],
      ['task.invalid_description', 'description'],
      ['task.invalid_due_date', 'dueDate'],
      ['task.assignee_not_participant', 'assigneeId'],
      ['task.assignee_not_eligible', 'assigneeId'],
    ]);
  });

  it.each(Object.entries(TASK_MESSAGES))(
    'says of %s that nothing was changed',
    (_, { title, message }) => {
      expect(title).not.toBe('');
      expect(message).toMatch(/Nada foi alterado/);
    },
  );
});
