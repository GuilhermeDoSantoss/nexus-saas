/**
 * A mudança de situação de uma tarefa: sobre qual versão ela é feita, e o que acontece quando a
 * tarefa já tinha mudado ou quando a resposta se perde. A regra em teste é uma: uma mudança nunca é
 * enviada de novo sem que a pessoa tenha visto a tarefa como está agora.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  confirmMove,
  describeSuperseded,
  moveTask,
} from '../../src/features/projects/task-move.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const TASK = 'e2000000-0000-4000-8000-000000000001';

const task = (status) => ({ id: TASK, title: 'Revisar o contrato', status });

const answer = (status, etag) =>
  new Response(JSON.stringify(task(status)), {
    headers: { 'Content-Type': 'application/json', ETag: etag },
  });

const problem = (status, code) =>
  new Response(JSON.stringify({ status, code }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });

/** Tudo o que foi pedido, como `MÉTODO If-Match corpo`. */
const asked = () =>
  fetch.mock.calls.map(([, { method, headers, body }]) =>
    [method, new Headers(headers).get('If-Match'), body].filter(Boolean).join(' '),
  );

let scope;

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('moveTask', () => {
  it('reads the version first when only the list was seen, and changes the state alone', async () => {
    fetch
      .mockResolvedValueOnce(answer('TODO', '"1"'))
      .mockResolvedValueOnce(answer('IN_PROGRESS', '"2"'));

    await expect(
      moveTask(scope, PORTAL, { task: task('TODO'), to: 'IN_PROGRESS' }),
    ).resolves.toMatchObject({ moved: true, value: task('IN_PROGRESS'), etag: '"2"' });

    expect(asked()).toEqual(['GET', 'PATCH "1" {"status":"IN_PROGRESS"}']);
  });

  it('changes nothing when the task is no longer in the state the person saw', async () => {
    fetch.mockResolvedValueOnce(answer('DONE', '"5"'));

    await expect(
      moveTask(scope, PORTAL, { task: task('IN_PROGRESS'), to: 'BLOCKED' }),
    ).resolves.toMatchObject({ moved: false, value: task('DONE'), etag: '"5"' });

    expect(asked()).toEqual(['GET']);
  });

  it('uses the version the person saw when it is known, without reading it again', async () => {
    fetch.mockResolvedValueOnce(answer('DONE', '"4"'));

    await moveTask(scope, PORTAL, { task: task('IN_PROGRESS'), etag: '"3"', to: 'DONE' });

    expect(asked()).toEqual(['PATCH "3" {"status":"DONE"}']);
  });

  it.each([
    [412, 'task.version_mismatch'],
    [409, 'task.invalid_transition'],
  ])('answers the task as it is now after %i %s, and does not ask again', async (status, code) => {
    fetch
      .mockResolvedValueOnce(problem(status, code))
      .mockResolvedValueOnce(answer('BLOCKED', '"9"'));

    await expect(
      moveTask(scope, PORTAL, { task: task('IN_PROGRESS'), etag: '"3"', to: 'DONE' }),
    ).resolves.toMatchObject({ moved: false, value: task('BLOCKED'), etag: '"9"' });

    expect(asked()).toEqual(['PATCH "3" {"status":"DONE"}', 'GET']);
  });

  it.each([
    [409, 'project.archived'],
    [422, 'task.assignee_not_eligible'],
    [403, 'authorization.permission_denied'],
  ])('lets the refusal %i %s through, reading nothing more', async (status, code) => {
    fetch.mockResolvedValueOnce(problem(status, code));

    await expect(
      moveTask(scope, PORTAL, { task: task('DONE'), etag: '"3"', to: 'IN_PROGRESS' }),
    ).rejects.toMatchObject({ status, code });
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('reads the task after a lost answer, and counts the change as made when it is there', async () => {
    fetch
      .mockRejectedValueOnce(new TypeError('connection reset'))
      .mockResolvedValueOnce(answer('IN_PROGRESS', '"4"'));

    await expect(
      moveTask(scope, PORTAL, { task: task('TODO'), etag: '"3"', to: 'IN_PROGRESS' }),
    ).resolves.toMatchObject({ moved: true, value: task('IN_PROGRESS'), etag: '"4"' });

    // Uma alteração e uma leitura: a mudança nunca é enviada outra vez.
    expect(asked()).toEqual(['PATCH "3" {"status":"IN_PROGRESS"}', 'GET']);
  });

  it.each([
    ['is still where it was', () => Promise.resolve(answer('TODO', '"3"'))],
    ['is somewhere else', () => Promise.resolve(answer('BLOCKED', '"7"'))],
    ['cannot be read either', () => Promise.reject(new TypeError('connection reset'))],
  ])('lets a lost answer through, as unknown, when the task %s', async (_, reading) => {
    fetch.mockRejectedValueOnce(new TypeError('connection reset')).mockImplementationOnce(reading);

    await expect(
      moveTask(scope, PORTAL, { task: task('TODO'), etag: '"3"', to: 'IN_PROGRESS' }),
    ).rejects.toMatchObject({ name: 'ApiError', outcomeUnknown: true });
    expect(asked()).toEqual(['PATCH "3" {"status":"IN_PROGRESS"}', 'GET']);
  });
});

describe('describeSuperseded', () => {
  it('says that there is nothing left to do when the task is already where it was wanted', () => {
    expect(describeSuperseded(task('IN_PROGRESS'), task('DONE'), 'DONE')).toEqual({
      variant: 'info',
      title: 'Não havia nada a mudar',
      message: 'A situação da tarefa já é “Concluída”.',
    });
  });

  it('names the state the task has now, and says that nothing was applied', () => {
    const { variant, message } = describeSuperseded(task('IN_PROGRESS'), task('BLOCKED'), 'DONE');

    expect(variant).toBe('danger');
    expect(message).toContain('A situação agora é “Bloqueada”');
    expect(message).toContain('não foi aplicado');
    // Pode ter sido a própria pessoa, por um pedido cuja resposta se perdeu.
    expect(message).not.toContain('Outra pessoa');
  });

  it('says that something else changed when the state is the same', () => {
    const { variant, message } = describeSuperseded(task('TODO'), task('TODO'), 'IN_PROGRESS');

    expect(variant).toBe('danger');
    expect(message).toContain('A situação continua a mesma');
    expect(message).not.toContain('Outra pessoa');
  });
});

describe('confirmMove', () => {
  afterEach(() => {
    document.body.replaceChildren();
  });

  it.each(['TODO', 'IN_PROGRESS', 'BLOCKED', 'DONE'])('asks nothing before %s', async (to) => {
    await expect(confirmMove(task('IN_PROGRESS'), to)).resolves.toBe(true);
    expect(document.querySelector('.modal')).toBeNull();
  });

  it('asks before a cancellation, which has no way back, with "Voltar" as the way out', async () => {
    const answered = confirmMove(task('IN_PROGRESS'), 'CANCELED');
    const modal = document.querySelector('.modal');
    await new Promise((resolve) =>
      modal.addEventListener('shown.bs.modal', resolve, { once: true }),
    );

    expect(modal.querySelector('.modal-title').textContent).toBe(
      'Cancelar a tarefa Revisar o contrato?',
    );
    expect(modal.textContent).toContain('não pode ser retomada');
    const back = [...modal.querySelectorAll('button')].find(
      ({ textContent }) => textContent === 'Voltar',
    );
    // Dois botões que dizem "cancelar" deixariam a pessoa adivinhando qual cancela o quê.
    expect(document.activeElement).toBe(back);
    back.click();

    await expect(answered).resolves.toBe(false);
  });
});
