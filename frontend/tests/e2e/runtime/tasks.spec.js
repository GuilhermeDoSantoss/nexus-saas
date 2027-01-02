/**
 * As tarefas de um projeto, de ponta a ponta, na interface construída e servida pela aplicação real
 * com o provedor de identidade real: um proprietário cria uma tarefa para uma pessoa da equipe, ela
 * a começa e a termina, duas abas editam a mesma tarefa e a segunda é avisada, quem vira Leitor
 * perde as tarefas em aberto e não recebe nenhuma outra, um cartão é arrastado para a coluna
 * seguinte, e as tarefas de um projeto arquivado só são lidas. Nada é simulado.
 *
 * Os outros projetos provam o que a página faz com cada resposta; estes cenários provam que a
 * página e a aplicação concordam: sobre o ciclo de vida, sobre quem pode fazer o quê, sobre a
 * versão por que uma mudança é julgada e sobre o dia do calendário em que uma tarefa vence.
 *
 * Pré-condições: o ambiente está no ar e NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js).
 *
 * Dados: um projeto por execução na organização de ../support/runtime-laboratory.js, arquivado pelo
 * último cenário ou, depois de uma interrupção, pela execução seguinte. A página do projeto e os
 * participantes dele são assunto de ./projects.spec.js, e por isso aqui são preparados pelo
 * contrato.
 *
 * Os cenários rodam em ordem e compartilham o que os primeiros produzem, como faz a história.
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

/** O que distingue os dados desta execução dos dados de todas as outras. */
const RUN = Date.now().toString(36);

/** A tarefa que o primeiro cenário cria na página e os outros acompanham. */
const TITLE = `Montar o relatório ${RUN}`;

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** @type {{ id: string, name: string } | undefined} o projeto desta execução */
let project;

/** O identificador da Carla na aplicação. */
let carlaId = '';

const NEEDS_PROJECT = 'Needs the project prepared by the first scenario of this run.';

const addressOf = (view) =>
  `/project?organization=${organization.id}&project=${project.id}&view=${view}`;
const column = (page, name) => page.getByRole('list', { name: `Tarefas: ${name}` });
/** Uma coluna inteira, que é o que recebe um cartão: uma vazia não tem lista dentro. */
const columnBox = (page, name) =>
  page
    .getByRole('region', { name: 'Quadro de tarefas' })
    .getByRole('region', { name: new RegExp(`^${name}`) });
const card = (list, title) => list.getByRole('listitem').filter({ hasText: title });
const taskList = (page) => page.getByRole('list', { name: 'Tarefas do projeto' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/**
 * O dia do calendário `days` dias depois de hoje onde o navegador está, como o contrato o escreve.
 */
const dayFromNow = (page, days) =>
  page.evaluate((offset) => {
    const date = new Date();
    date.setDate(date.getDate() + offset);
    const two = (part) => String(part).padStart(2, '0');
    return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`;
  }, days);

/** A tarefa com um título, como a aplicação a tem. */
const stored = async (page, title) =>
  (await listTasks(page, organization.id, project.id)).find((task) => task.title === title);

/** Abre uma tarefa pelo título dela e espera até o diálogo poder ser operado. */
async function openTask(page, title) {
  await page.getByRole('button', { name: title, exact: true }).click();
  await expect(dialog(page).getByRole('heading', { name: 'Descrição' })).toBeVisible();
  await expect(dialog(page)).toBeFocused();
}

/** Abre a edição de uma tarefa e espera até os campos dela estarem lá. */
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

  // O cartão está onde nasce uma tarefa nova, com a pessoa dela e o prazo já vencido.
  await expect(toast(page, 'Tarefa criada')).toBeVisible();
  const created = card(column(page, 'A fazer'), TITLE);
  await expect(created).toContainText(CARLA.name);
  await expect(created).toContainText('Atrasada');

  // Foi enviada uma vez, como digitada, sem os espaços em volta do título.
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

    // As tarefas dela, por um endereço que ela pode guardar: a tarefa de ninguém não está entre
    // elas.
    await expect(taskList(carla).getByRole('listitem')).toHaveCount(1);
    await expect(card(taskList(carla), TITLE)).toContainText(`${CARLA.name} (você)`);

    // Um aperto para cada passo do caminho habitual.
    await carla.getByRole('button', { name: `Iniciar ${TITLE}` }).click();
    await expect(toast(carla, 'Tarefa iniciada')).toBeVisible();
    await expect(card(taskList(carla), TITLE)).toContainText('Em andamento');
    expect((await stored(carla, TITLE)).status).toBe('IN_PROGRESS');
    await carla.getByRole('button', { name: `Concluir ${TITLE}` }).click();
    await expect(toast(carla, 'Tarefa concluída')).toBeVisible();
    await expect(card(taskList(carla), TITLE)).toContainText('Concluída');
    // O dia passou, mas uma tarefa terminada não está atrasada.
    await expect(card(taskList(carla), TITLE)).not.toContainText('Atrasada');
    expect((await stored(carla, TITLE)).status).toBe('DONE');

    // Não se oferece criação nem edição, nem passo nenhum de uma tarefa que não é dela.
    await carla.goto(addressOf('list'));
    await expect(card(taskList(carla), others)).toBeVisible();
    await expect(carla.getByRole('button', { name: 'Nova tarefa' })).toHaveCount(0);
    await expect(carla.getByRole('button', { name: `Iniciar ${others}` })).toHaveCount(0);
    await openTask(carla, TITLE);
    await expect(dialog(carla).getByRole('button', { name: 'Editar tarefa' })).toHaveCount(0);
    console.expectClean();
    await expectAccessible(carla);

    // O que a página não oferece, a aplicação recusa: a regra não está na interface.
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
  /** @type {number[]} a situação de toda resposta a uma mudança que esta aba enviou */
  const answers = [];
  other.on('response', (response) => {
    if (response.request().method() === 'PATCH') {
      answers.push(response.status());
    }
  });

  // As duas abrem o formulário na mesma versão, e cada uma muda o título.
  await openEdition(page, title);
  await openEdition(other, title);
  const first = `Publicar a pauta revisada ${RUN}`;
  const second = `Publicar a pauta final ${RUN}`;
  await dialog(page).getByLabel('Título').fill(first);
  await dialog(other).getByLabel('Título').fill(second);

  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(page, 'Tarefa atualizada')).toBeVisible();

  // A aplicação recusa o segundo salvamento; a página mantém o que foi digitado e mostra o que a
  // tarefa é agora. Nada foi sobrescrito.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(dialog(other).getByRole('alert')).toContainText(
    'A tarefa mudou enquanto você editava',
  );
  await expect(dialog(other).getByLabel('Título')).toHaveValue(second);
  await expect(dialog(other).locator('.nx-version-notice dd')).toHaveText([first]);
  expect(answers).toEqual([412]);
  expect(await stored(other, first)).toBeDefined();
  await expectAccessible(other);

  // Só o segundo salvamento, feito depois de ver o outro título, o substitui.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(other, 'Tarefa atualizada')).toBeVisible();
  expect(answers).toEqual([412, 200]);
  expect(await stored(other, second)).toBeDefined();
  expect(await stored(other, first)).toBeUndefined();

  // A segunda aba leva a tarefa até o fim enquanto a primeira ainda a mostra em "A fazer". Se ali
  // fosse pedido o começo dela, a aplicação aceitaria: a partir de uma tarefa terminada, isso é uma
  // reabertura. A página descobre que o cartão está atrasado, não muda nada e mostra a tarefa como
  // ela está.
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

  // Uma tarefa que não foi começada não pode ser terminada: soltá-la não pede nada à aplicação.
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
    // A terminada mantém quem a fez.
    await expect(card(taskList(page), TITLE)).toContainText(CARLA.name);

    // Ela ainda participa do projeto, e o formulário não a oferece.
    await openEdition(page, title);
    await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
    const offered = await dialog(page)
      .getByLabel('Responsável')
      .locator('option:not([disabled])')
      .allTextContents();
    expect(offered).toEqual(['Sem responsável', `${BRUNO.name} (você)`]);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await expect(page.locator('.modal')).toHaveCount(0);

    // Nem a aplicação aceita isso de quem pede sem o formulário.
    const refused = await changeTask(page, organization.id, project.id, id, {
      assigneeId: carlaId,
    });
    expect(refused.status).toBe(422);
    expect(refused.body.code).toBe('task.assignee_not_eligible');

    // Reabrir devolve o trabalho a quem o fez: recusado enquanto ela é Leitora, e explicado.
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

  // A aplicação recusa tanto uma tarefa nova quanto uma mudança de uma existente.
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
