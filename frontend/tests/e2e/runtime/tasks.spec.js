/**
 * The tasks of a project, end to end, on the built interface served by the real application with
 * the real identity provider: an owner creates a task for a member, the member starts and
 * finishes it, two tabs edit the same task and the second one is told, a member who becomes
 * Leitor loses the open tasks and receives no other, a card is dragged to the next column, and
 * the tasks of an archived project are only read. Nothing is simulated.
 *
 * The other projects prove what the page does with each answer; these scenarios prove that the
 * page and the application agree: on the life cycle, on who may do what, on the version a change
 * is judged by and on the calendar day a task is due.
 *
 * Preconditions: the environment is up and NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js).
 *
 * Data: one project per run in the organization of ../support/runtime-laboratory.js, archived by
 * the last scenario or, after an interruption, by the next run. The page of the project and its
 * participants belong to ./projects.spec.js, so here they are set up through the contract.
 *
 * The scenarios run in order and share what the first ones produce, as the story does.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  addParticipant,
  changeMemberRole,
  changeTask,
  createProject,
  createTask,
  csrfHeader,
  listTasks,
} from '../support/runtime-api.js';
import {
  LIMIT_SPENT,
  laboratory,
  leaveAsFound,
  withCarlaAsMember,
} from '../support/runtime-laboratory.js';
import { BRUNO, CARLA, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

/** The task the first scenario creates on the page and the others follow. */
const TITLE = `Montar o relatório ${RUN}`;

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** @type {{ id: string, name: string } | undefined} the project of this run */
let project;

/** Identifier of Carla in the application. */
let carlaId = '';

const NEEDS_PROJECT = 'Needs the project prepared by the first scenario of this run.';

const addressOf = (view) =>
  `/project?organization=${organization.id}&project=${project.id}&view=${view}`;
const column = (page, name) => page.getByRole('list', { name: `Tarefas: ${name}` });
/** A column as a whole, which is what takes a card: an empty one has no list inside. */
const columnBox = (page, name) =>
  page
    .getByRole('region', { name: 'Quadro de tarefas' })
    .getByRole('region', { name: new RegExp(`^${name}`) });
const card = (list, title) => list.getByRole('listitem').filter({ hasText: title });
const taskList = (page) => page.getByRole('list', { name: 'Tarefas do projeto' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/** The calendar day `days` after today where the browser is, as the contract writes it. */
const dayFromNow = (page, days) =>
  page.evaluate((offset) => {
    const date = new Date();
    date.setDate(date.getDate() + offset);
    const two = (part) => String(part).padStart(2, '0');
    return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`;
  }, days);

/** The task with a title, as the application has it. */
const stored = async (page, title) =>
  (await listTasks(page, organization.id, project.id)).find((task) => task.title === title);

/** Opens a task from its title and waits until the dialog can be operated. */
async function openTask(page, title) {
  await page.getByRole('button', { name: title, exact: true }).click();
  await expect(dialog(page).getByRole('heading', { name: 'Descrição' })).toBeVisible();
  await expect(dialog(page)).toBeFocused();
}

/** Opens the edition of a task and waits until its fields are there. */
async function openEdition(page, title) {
  await openTask(page, title);
  await dialog(page).getByRole('button', { name: 'Editar tarefa' }).click();
  await expect(dialog(page).getByLabel('Título')).toBeFocused();
}

test('an owner creates a task for a member, and the application stores what was typed', async ({
  page,
  browser,
}) => {
  await signIn(page, BRUNO);
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  await leaveAsFound(page, organization.id);
  carlaId = await withCarlaAsMember(page, browser, organization.id);
  project = await createProject(page, organization.id, { name: `Entregas do mês ${RUN}` });
  await addParticipant(page, organization.id, project.id, carlaId);
  const console = watchConsole(page);
  /** @type {import('@playwright/test').Request[]} */
  const creations = [];
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/tasks')) {
      creations.push(request);
    }
  });

  await page.goto(addressOf('board'));
  await expect(page.getByRole('heading', { level: 2, name: 'Tarefas' })).toBeVisible();
  await expect(page.getByText('Nenhuma tarefa em andamento.')).toBeVisible();

  const yesterday = await dayFromNow(page, -1);
  await page.getByRole('button', { name: 'Nova tarefa' }).first().click();
  await dialog(page).getByLabel('Título').fill(`  ${TITLE}  `);
  await dialog(page).getByLabel('Descrição (opcional)').fill('Dados do trimestre.\nCom resumo.');
  await dialog(page).getByLabel('Responsável').selectOption({ label: CARLA.name });
  await dialog(page).getByLabel('Prazo (opcional)').fill(yesterday);
  await dialog(page).getByRole('button', { name: 'Criar tarefa' }).click();

  // The card is where a new task is born, with its person and the due date already passed.
  await expect(toast(page, 'Tarefa criada')).toBeVisible();
  const created = card(column(page, 'A fazer'), TITLE);
  await expect(created).toContainText(CARLA.name);
  await expect(created).toContainText('Atrasada');

  // It was sent once, as typed, without the spaces around the title.
  expect(creations).toHaveLength(1);
  const task = await stored(page, TITLE);
  expect(task).toMatchObject({
    description: 'Dados do trimestre.\nCom resumo.',
    status: 'TODO',
    assigneeId: carlaId,
    dueDate: yesterday,
  });
  console.expectClean();
  await expectAccessible(page);
});

test('the member who does the task starts and finishes it, and changes nothing else', async ({
  page,
  browser,
}) => {
  test.skip(!project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const others = `Conferir os contratos ${RUN}`;
  const { id: othersId } = await createTask(page, organization.id, project.id, { title: others });
  const { id: ownId } = await stored(page, TITLE);

  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    const console = watchConsole(carla);
    await carla.goto(`${addressOf('list')}&assignee=me`);

    // Her own tasks, by an address she can keep: the task of nobody is not among them.
    await expect(taskList(carla).getByRole('listitem')).toHaveCount(1);
    await expect(card(taskList(carla), TITLE)).toContainText(`${CARLA.name} (você)`);

    // One press for each step of the usual path.
    await carla.getByRole('button', { name: `Iniciar ${TITLE}` }).click();
    await expect(toast(carla, 'Tarefa iniciada')).toBeVisible();
    await expect(card(taskList(carla), TITLE)).toContainText('Em andamento');
    expect((await stored(carla, TITLE)).status).toBe('IN_PROGRESS');
    await carla.getByRole('button', { name: `Concluir ${TITLE}` }).click();
    await expect(toast(carla, 'Tarefa concluída')).toBeVisible();
    await expect(card(taskList(carla), TITLE)).toContainText('Concluída');
    // The day has passed, but a finished task is not late.
    await expect(card(taskList(carla), TITLE)).not.toContainText('Atrasada');
    expect((await stored(carla, TITLE)).status).toBe('DONE');

    // Neither creation nor edition is offered, nor any step of a task that is not hers.
    await carla.goto(addressOf('list'));
    await expect(card(taskList(carla), others)).toBeVisible();
    await expect(carla.getByRole('button', { name: 'Nova tarefa' })).toHaveCount(0);
    await expect(carla.getByRole('button', { name: `Iniciar ${others}` })).toHaveCount(0);
    await openTask(carla, TITLE);
    await expect(dialog(carla).getByRole('button', { name: 'Editar tarefa' })).toHaveCount(0);
    console.expectClean();
    await expectAccessible(carla);

    // What the page does not offer, the application refuses: the rule is not in the interface.
    const refusals = [
      await changeTask(carla, organization.id, project.id, ownId, { title: 'Outro título' }),
      await changeTask(carla, organization.id, project.id, othersId, { status: 'IN_PROGRESS' }),
    ];
    for (const { status, body } of refusals) {
      expect(status).toBe(403);
      expect(body.code).toBe('authorization.permission_denied');
    }
  } finally {
    await carlas.close();
  }
});

test('two tabs edit the same task: the second is told, keeps its text and decides again', async ({
  page,
  context,
}) => {
  test.skip(!project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const title = `Publicar a pauta ${RUN}`;
  await createTask(page, organization.id, project.id, { title });
  const other = await context.newPage();
  await page.goto(addressOf('board'));
  await other.goto(addressOf('board'));
  /** @type {number[]} the status of every answer to a change this tab sent */
  const answers = [];
  other.on('response', (response) => {
    if (response.request().method() === 'PATCH') {
      answers.push(response.status());
    }
  });

  // Both open the form on the same version, and each changes the title.
  await openEdition(page, title);
  await openEdition(other, title);
  const first = `Publicar a pauta revisada ${RUN}`;
  const second = `Publicar a pauta final ${RUN}`;
  await dialog(page).getByLabel('Título').fill(first);
  await dialog(other).getByLabel('Título').fill(second);

  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(page, 'Tarefa atualizada')).toBeVisible();

  // The application refuses the second save; the page keeps what was typed and shows what the
  // task is now. Nothing was overwritten.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(dialog(other).getByRole('alert')).toContainText(
    'A tarefa mudou enquanto você editava',
  );
  await expect(dialog(other).getByLabel('Título')).toHaveValue(second);
  await expect(dialog(other).locator('.nx-version-notice dd')).toHaveText([first]);
  expect(answers).toEqual([412]);
  expect(await stored(other, first)).toBeDefined();
  await expectAccessible(other);

  // Only the second save, made after seeing the other title, replaces it.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(other, 'Tarefa atualizada')).toBeVisible();
  expect(answers).toEqual([412, 200]);
  expect(await stored(other, second)).toBeDefined();
  expect(await stored(other, first)).toBeUndefined();

  // The second tab takes the task to the end while the first still shows it in "A fazer". Asked
  // there to start it, the application would accept: from a finished task that is a reopening.
  // The page finds out that the card is behind, changes nothing and shows the task as it is.
  await other.getByRole('button', { name: `Iniciar ${second}` }).click();
  await other.getByRole('button', { name: `Concluir ${second}` }).click();
  await expect(card(column(other, 'Concluídas'), second)).toBeVisible();
  await expect(card(column(page, 'A fazer'), first)).toBeVisible();
  await page.getByRole('button', { name: `Iniciar ${first}` }).click();
  await expect(toast(page, 'A tarefa mudou antes do seu pedido')).toContainText('Concluída');
  await expect(card(column(page, 'Concluídas'), second)).toBeVisible();
  await expect(card(column(page, 'A fazer'), first)).toHaveCount(0);
  expect((await stored(page, second)).status).toBe('DONE');
  await other.close();
});

test('a card dragged to the next column changes the task, and a column out of reach does not', async ({
  page,
}) => {
  test.skip(!project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const title = `Revisar o orçamento ${RUN}`;
  await createTask(page, organization.id, project.id, { title });
  await page.goto(addressOf('board'));
  const todo = card(column(page, 'A fazer'), title);
  await expect(todo).toBeVisible();

  // A task that was not started cannot be finished: the drop asks nothing of the application.
  await todo.dragTo(columnBox(page, 'Concluídas'));
  await expect(todo).toBeVisible();
  expect((await stored(page, title)).status).toBe('TODO');

  await todo.dragTo(columnBox(page, 'Em andamento'));
  await expect(card(column(page, 'Em andamento'), title)).toBeVisible();
  await expect(toast(page, 'Tarefa iniciada')).toBeVisible();
  expect((await stored(page, title)).status).toBe('IN_PROGRESS');
});

test('a member who becomes Leitor loses the open tasks and is not offered another', async ({
  page,
}) => {
  test.skip(!project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const title = `Atualizar o cadastro ${RUN}`;
  const { id } = await createTask(page, organization.id, project.id, {
    title,
    assigneeId: carlaId,
  });

  await changeMemberRole(page, organization.id, carlaId, 'VIEWER');
  try {
    await page.goto(addressOf('list'));
    await expect(card(taskList(page), title)).toContainText('Sem responsável');
    // The finished one keeps who did it.
    await expect(card(taskList(page), TITLE)).toContainText(CARLA.name);

    // She still participates in the project, and the form does not offer her.
    await openEdition(page, title);
    await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
    const offered = await dialog(page)
      .getByLabel('Responsável')
      .locator('option:not([disabled])')
      .allTextContents();
    expect(offered).toEqual(['Sem responsável', `${BRUNO.name} (você)`]);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await expect(page.locator('.modal')).toHaveCount(0);

    // Nor does the application accept it from anybody who asks without the form.
    const refused = await changeTask(page, organization.id, project.id, id, {
      assigneeId: carlaId,
    });
    expect(refused.status).toBe(422);
    expect(refused.body.code).toBe('task.assignee_not_eligible');

    // Reopening gives work back to who did it: refused while she is a Leitor, and explained.
    await page.getByRole('button', { name: `Reabrir ${TITLE}` }).click();
    await expect(toast(page, 'O responsável não pode receber esta tarefa de volta')).toBeVisible();
    expect((await stored(page, TITLE)).status).toBe('DONE');
  } finally {
    await changeMemberRole(page, organization.id, carlaId, 'MEMBER');
  }
});

test('the tasks of an archived project are read, and nothing changes them', async ({ page }) => {
  test.skip(!project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const before = await listTasks(page, organization.id, project.id);
  await leaveAsFound(page, organization.id);

  const console = watchConsole(page);
  await page.goto(addressOf('board'));
  await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toBeVisible();
  await expect(card(column(page, 'Concluídas'), TITLE)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Nova tarefa' })).toHaveCount(0);
  await expect(page.getByRole('button', { name: `Reabrir ${TITLE}` })).toHaveCount(0);
  await openTask(page, TITLE);
  await expect(dialog(page).getByRole('button')).toHaveCount(1);
  await expect(dialog(page).getByRole('button')).toHaveAccessibleName('Fechar');
  console.expectClean();
  await expectAccessible(page);

  // The application refuses both a new task and a change of an existing one.
  const created = await page.request.post(
    `/app/api/v1/organizations/${organization.id}/projects/${project.id}/tasks`,
    { headers: await csrfHeader(page), data: { title: 'Depois do arquivamento' } },
  );
  expect(created.status()).toBe(409);
  expect((await created.json()).code).toBe('project.archived');
  const { id } = before.find((task) => task.title === TITLE);
  const changed = await changeTask(page, organization.id, project.id, id, {
    status: 'IN_PROGRESS',
  });
  expect(changed.status).toBe(409);
  expect(changed.body.code).toBe('project.archived');
  expect(await listTasks(page, organization.id, project.id)).toEqual(before);
});
