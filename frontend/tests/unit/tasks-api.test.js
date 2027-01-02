/**
 * O contrato de tarefas da interface: os caminhos, as consultas, os corpos e o cabeçalho de versão
 * com que cada requisição é enviada.
 *
 * Toda requisição passa pelo escopo de uma organização, então o endereço é conferido inteiro. Uma
 * mudança em uma tarefa nomeia a versão sobre a qual foi feita, que é o que impede uma pessoa de
 * sobrescrever outra em silêncio, e um campo ausente se distingue de um esvaziado: a API mantém o
 * primeiro e remove o segundo.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  createTask,
  listTasks,
  readTask,
  updateTask,
} from '../../src/features/projects/tasks-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const PORTAL = 'd1000000-0000-4000-8000-000000000001';
const TASKS = `/app/api/v1/organizations/${AURORA}/projects/${PORTAL}/tasks`;
const TASK = 'e2000000-0000-4000-8000-000000000001';
const ANA = '5a1f0c2e-7b3d-4c8a-9e6f-1d2c3b4a5f60';

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

/** Uma recusa como o backend a envia: Problem Details, com o código que a interface lê. */
const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

/** Com o que a última requisição foi enviada. */
const sent = () => {
  const [address, options] = fetch.mock.calls.at(-1);
  const headers = new Headers(options.headers);
  return {
    address,
    method: options.method,
    body: options.body === undefined ? undefined : JSON.parse(options.body),
    csrf: headers.get('X-XSRF-TOKEN'),
    ifMatch: headers.get('If-Match'),
  };
};

const task = (overrides = {}) => ({
  id: TASK,
  projectId: PORTAL,
  title: 'Revisar o contrato',
  description: null,
  status: 'TODO',
  assigneeId: null,
  dueDate: null,
  createdBy: ANA,
  createdAt: '2027-01-08T12:00:00Z',
  updatedAt: '2027-01-08T12:00:00Z',
  ...overrides,
});

let scope;

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
  scope = createOrganizationScope(AURORA);
});

describe('listTasks', () => {
  it('asks for one page of every task when there is no filter', async () => {
    const page = { items: [task()], nextCursor: null };
    fetch.mockResolvedValue(json(page));

    await expect(listTasks(scope, PORTAL, { cursor: null, limit: 25 })).resolves.toEqual(page);

    expect(sent()).toMatchObject({ address: `${TASKS}?limit=25`, method: 'GET' });
  });

  it('sends the state, the person and the cursor, encoded', async () => {
    fetch.mockResolvedValue(json({ items: [], nextCursor: null }));

    await listTasks(scope, PORTAL, {
      status: 'IN_PROGRESS',
      assigneeId: ANA,
      cursor: 'a+b/c=',
      limit: 10,
    });

    expect(sent().address).toBe(
      `${TASKS}?status=IN_PROGRESS&assigneeId=${ANA}&limit=10&cursor=a%2Bb%2Fc%3D`,
    );
  });

  it('asks for nothing with a project that has not the form of an identifier', async () => {
    await expect(
      (async () => listTasks(scope, '../members', { cursor: null, limit: 25 }))(),
    ).rejects.toThrow();
    expect(fetch).not.toHaveBeenCalled();
  });

  it('is cancelled by the signal of the caller', async () => {
    const controller = new AbortController();
    fetch.mockImplementation(
      (_, { signal }) =>
        new Promise((_resolve, reject) => {
          signal.addEventListener('abort', () => reject(signal.reason));
        }),
    );

    const reading = listTasks(scope, PORTAL, {
      cursor: null,
      limit: 25,
      signal: controller.signal,
    });
    controller.abort();

    await expect(reading).rejects.toMatchObject({ name: 'AbortError' });
  });
});

describe('createTask', () => {
  it('sends every field that was filled, and answers the task with its version', async () => {
    const created = task({
      description: 'Com o jurídico.',
      assigneeId: ANA,
      dueDate: '2027-02-01',
    });
    fetch.mockResolvedValue(json(created, { status: 201, headers: { ETag: '"0"' } }));

    await createTask(scope, PORTAL, {
      title: 'Revisar o contrato',
      description: 'Com o jurídico.',
      assigneeId: ANA,
      dueDate: '2027-02-01',
    });

    expect(sent()).toEqual({
      address: TASKS,
      method: 'POST',
      body: {
        title: 'Revisar o contrato',
        description: 'Com o jurídico.',
        assigneeId: ANA,
        dueDate: '2027-02-01',
      },
      csrf: 'token-1',
      ifMatch: null,
    });
  });

  it('leaves out what was not filled, and never sends a state', async () => {
    fetch.mockResolvedValue(json(task(), { status: 201, headers: { ETag: '"0"' } }));

    await expect(
      createTask(scope, PORTAL, {
        title: 'Revisar o contrato',
        description: null,
        assigneeId: null,
        dueDate: null,
      }),
    ).resolves.toEqual(task());

    expect(sent().body).toEqual({ title: 'Revisar o contrato' });
  });

  /**
   * A API não tem chave de idempotência para uma tarefa: uma segunda requisição seria uma segunda
   * tarefa.
   */
  it('is sent once, whatever becomes of it', async () => {
    fetch.mockRejectedValue(new TypeError('connection reset'));

    await expect(
      createTask(scope, PORTAL, {
        title: 'Revisar o contrato',
        description: null,
        assigneeId: null,
        dueDate: null,
      }),
    ).rejects.toMatchObject({ name: 'ApiError' });
    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('readTask', () => {
  it('answers the task next to the tag of its version', async () => {
    fetch.mockResolvedValue(json(task(), { headers: { ETag: '"3.x"' } }));

    await expect(readTask(scope, PORTAL, TASK)).resolves.toMatchObject({
      value: task(),
      etag: '"3.x"',
    });
    expect(sent()).toMatchObject({ address: `${TASKS}/${TASK}`, method: 'GET' });
  });

  it('asks for nothing with a task that has not the form of an identifier', async () => {
    await expect((async () => readTask(scope, PORTAL, 'x/../y'))()).rejects.toThrow();
    expect(fetch).not.toHaveBeenCalled();
  });

  it('reports a task that is not there by its code', async () => {
    fetch.mockResolvedValue(problem(404, 'task.not_found'));

    await expect(readTask(scope, PORTAL, TASK)).rejects.toMatchObject({
      status: 404,
      code: 'task.not_found',
    });
  });
});

describe('updateTask', () => {
  it('sends only the changes, on the version they were made on', async () => {
    const saved = task({ status: 'IN_PROGRESS' });
    fetch.mockResolvedValue(json(saved, { headers: { ETag: '"4.x"' } }));

    await expect(
      updateTask(scope, PORTAL, TASK, { status: 'IN_PROGRESS' }, '"3.x"'),
    ).resolves.toMatchObject({ value: saved, etag: '"4.x"' });

    expect(sent()).toEqual({
      address: `${TASKS}/${TASK}`,
      method: 'PATCH',
      body: { status: 'IN_PROGRESS' },
      csrf: 'token-1',
      ifMatch: '"3.x"',
    });
  });

  it('keeps the null of what is removed: absent, the API would keep the value', async () => {
    fetch.mockResolvedValue(json(task(), { headers: { ETag: '"4.x"' } }));

    await updateTask(
      scope,
      PORTAL,
      TASK,
      { description: null, assigneeId: null, dueDate: null },
      '"3.x"',
    );

    expect(sent().body).toEqual({ description: null, assigneeId: null, dueDate: null });
  });

  it.each([
    [412, 'task.version_mismatch'],
    [409, 'task.invalid_transition'],
    [409, 'project.archived'],
    [422, 'task.assignee_not_eligible'],
    [403, 'authorization.permission_denied'],
  ])(
    'reports the refusal %i %s by its code, and never repeats the change',
    async (status, code) => {
      fetch.mockResolvedValue(problem(status, code));

      await expect(
        updateTask(scope, PORTAL, TASK, { status: 'DONE' }, '"3.x"'),
      ).rejects.toMatchObject({ status, code });
      expect(fetch).toHaveBeenCalledTimes(1);
    },
  );
});
