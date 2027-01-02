/**
 * As configurações e a trilha de auditoria de uma organização, de ponta a ponta, na interface
 * construída e servida pela aplicação real com o provedor de identidade real: um proprietário muda
 * o nome, uma segunda aba na versão antiga é avisada em vez de sobrescrevê-lo, as duas mudanças
 * estão na trilha sem os nomes nelas, os filtros e as páginas da trilha são os que a aplicação
 * responde, e quem lê o quê segue o papel. Nada é simulado.
 *
 * Os outros projetos provam o que as páginas fazem com cada resposta; estes cenários provam que as
 * páginas e a aplicação concordam: a versão de uma organização, os instantes em que um dia da
 * pessoa se transforma, os filtros, o cursor preso a eles, e os identificadores que as páginas
 * tiram de um evento para pedir o histórico do item dele.
 *
 * Pré-condições e dados: os de ./overview.spec.js. A organização recebe o nome de volta no fim. Os
 * cenários rodam em ordem e compartilham o que os primeiros produzem.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  changeMemberRole,
  createProject,
  createTask,
  csrfHeader,
  listOrganizations,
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

/** O nome que a organização tem entre as execuções (../support/runtime-laboratory.js). */
const LABORATORY_NAME = 'Laboratório de Projetos';

/**
 * Uma tarefa a mais do que cabe em uma página da trilha, para o histórico dela ter uma segunda
 * página.
 */
const TASKS = 26;

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** @type {string | undefined} a Carla na aplicação */
let carlaId;

/** @type {{ id: string, name: string } | undefined} o projeto cujo histórico é lido */
let project;

const NEEDS_ORGANIZATION = 'Needs the organization set up by the first scenario of this run.';

const settingsOf = (id) => `/settings?organization=${id}`;
const auditOf = (id) => `/audit?organization=${id}`;
const apiOf = (id) => `/app/api/v1/organizations/${id}`;
const heading = (page) => page.getByRole('heading', { level: 1 });
const section = (page, name) =>
  page.getByRole('navigation', { name: 'Seções da organização' }).getByRole('link', { name });
const eyebrow = (page) => page.locator('.nx-page-header__eyebrow');
const dialog = (page) => page.getByRole('dialog', { name: 'Alterar o nome da organização' });
const events = (page) =>
  page.getByRole('list', { name: 'Eventos da organização' }).getByRole('listitem');
const sentences = (page) => page.locator('.nx-activity__text');
const filters = (page) => page.getByRole('form', { name: 'Filtros do histórico' });

/** Digita um nome no diálogo aberto e o salva. */
async function save(page, name) {
  await dialog(page).getByLabel('Nome', { exact: true }).fill(name);
  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
}

/** O nome que a aplicação tem agora para a organização. */
const storedName = async (page) =>
  (await listOrganizations(page)).find(({ id }) => id === organization.id).name;

test('an owner changes the name; a tab on the older version overwrites nothing until told', async ({
  page,
  browser,
  context,
}) => {
  await signIn(page, BRUNO);
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  carlaId = await withCarlaAsMember(page, browser, organization.id);
  const console = watchConsole(page);
  const other = await context.newPage();
  /** @type {number[]} a situação de toda resposta a uma mudança que a segunda aba enviou */
  const answers = [];
  other.on('response', (response) => {
    if (response.request().method() === 'PATCH') {
      answers.push(response.status());
    }
  });

  await page.goto(`/overview?organization=${organization.id}`);
  await section(page, 'Configurações').click();
  await expect(page).toHaveURL(settingsOf(organization.id));
  await expect(page.getByRole('main')).toContainText(organization.id);
  await other.goto(settingsOf(organization.id));
  await page.getByRole('button', { name: 'Alterar nome' }).click();
  await other.getByRole('button', { name: 'Alterar nome' }).click();

  // A primeira aba salva, e tudo nela que nomeia a organização acompanha.
  const first = `Laboratório revisado ${RUN}`;
  const second = `Laboratório renomeado ${RUN}`;
  await save(page, first);
  await expect(dialog(page)).toHaveCount(0);
  await expect(eyebrow(page)).toHaveText(first);
  await expect(page.getByRole('banner')).toContainText(first);
  await expectAccessible(page);

  // A segunda salva sobre a versão que abriu: é recusada, e mostra o nome em vigor.
  await save(other, second);
  await expect(dialog(other)).toContainText('Nome atual');
  await expect(dialog(other)).toContainText(first);
  await expect(dialog(other).getByLabel('Nome', { exact: true })).toHaveValue(second);
  expect(await storedName(other)).toBe(first);

  // Só o segundo salvamento, feito depois de ver o outro nome, o substitui.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(dialog(other)).toHaveCount(0);
  await expect(eyebrow(other)).toHaveText(second);
  expect(answers).toEqual([412, 200]);
  expect(await storedName(other)).toBe(second);
  await other.close();
  console.expectClean();
});

test('both changes are in the trail, newest first, and the trail keeps no name in them', async ({
  page,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page, BRUNO);
  const console = watchConsole(page);
  await page.goto(settingsOf(organization.id));

  await section(page, 'Auditoria').click();

  await expect(page).toHaveURL(auditOf(organization.id));
  await expect(sentences(page).nth(0)).toHaveText('Você alterou o nome da organização');
  await expect(sentences(page).nth(1)).toHaveText('Você alterou o nome da organização');
  await expect(events(page).nth(0)).toContainText('Organização');
  await expect(events(page).first()).not.toContainText(RUN);
  await expectAccessible(page);
  console.expectClean();
});

test('the filters, the days and the pages are the ones the application answers', async ({
  page,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  test.slow();
  await signIn(page, BRUNO);
  await leaveAsFound(page, organization.id);
  project = await createProject(page, organization.id, { name: `Auditoria ${RUN}` });
  for (let index = 0; index < TASKS; index += 1) {
    await createTask(page, organization.id, project.id, { title: `Tarefa ${index} ${RUN}` });
  }
  const console = watchConsole(page);
  await page.goto(auditOf(organization.id));

  // Por tipo: só tarefas, página a página, com o cursor da aplicação.
  await filters(page).getByLabel('Recurso').selectOption({ label: 'Tarefas' });
  await filters(page).getByLabel('Ação').selectOption({ label: 'Tarefa criada' });
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(sentences(page)).toHaveText(Array(25).fill('Você criou uma tarefa'));
  const newest = await events(page).first().getByRole('link').getAttribute('href');
  await page.getByRole('button', { name: 'Próxima' }).click();
  await expect(page.getByRole('main')).toContainText('Página 2');
  await expect(sentences(page).first()).toHaveText('Você criou uma tarefa');
  expect(await events(page).first().getByRole('link').getAttribute('href')).not.toBe(newest);

  // Por dia, como a pessoa conta os dias: hoje os tem, amanhã não tem nenhum.
  const day = (offset) =>
    page.evaluate((days) => {
      const date = new Date();
      date.setDate(date.getDate() + days);
      return new Intl.DateTimeFormat('sv-SE').format(date);
    }, offset);
  await filters(page)
    .getByLabel('De', { exact: true })
    .fill(await day(-1));
  await filters(page)
    .getByLabel('Até')
    .fill(await day(0));
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(page.getByRole('main')).toContainText('Página 1');
  await expect(events(page)).toHaveCount(25);
  // Um período que terminou ontem não tem nada do que esta execução criou, seja lá o que mais ele
  // traga.
  await filters(page)
    .getByLabel('Até')
    .fill(await day(-1));
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(page.locator(`a[href="${newest}"]`)).toHaveCount(0);
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  await expect(page.locator(`a[href="${newest}"]`)).toHaveCount(0);
  await filters(page).getByLabel('Até').fill('');
  await filters(page)
    .getByLabel('De', { exact: true })
    .fill(await day(2));
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(page.getByRole('main')).toContainText('Nenhum evento com estes filtros');
  await page.getByRole('button', { name: 'Ver todos os eventos' }).click();
  await expect(events(page)).toHaveCount(25);

  // O histórico de um item, pelo identificador que o evento leva.
  await filters(page).getByLabel('Recurso').selectOption({ label: 'Projetos' });
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(sentences(page).first()).toHaveText('Você criou um projeto');
  await events(page).first().getByRole('link', { name: 'Histórico deste projeto' }).click();
  await expect(page.locator('.nx-note')).toContainText('Histórico deste projeto');
  await expect(sentences(page)).toHaveText(['Você criou um projeto']);
  await events(page).getByRole('link', { name: 'Abrir projeto' }).click();
  await expect(heading(page)).toHaveText(project.name);
  console.expectClean();
});

test('an administrador reads both pages and changes no name; a membro reads neither', async ({
  page,
  browser,
}) => {
  test.skip(!organization || !carlaId, NEEDS_ORGANIZATION);
  await signIn(page, BRUNO);
  await changeMemberRole(page, organization.id, carlaId, 'ADMIN');
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    /**
     * O que a aplicação responde a uma mudança de nome que a Carla envia, com página ou sem ela.
     */
    const attempt = async () => {
      const { etag } = (await carla.request.get(apiOf(organization.id))).headers();
      const answer = await carla.request.patch(apiOf(organization.id), {
        headers: { ...(await csrfHeader(carla)), 'If-Match': etag },
        data: { name: 'Nome que ninguém autorizou' },
      });
      return [answer.status(), (await answer.json()).code];
    };

    await carla.goto(settingsOf(organization.id));
    await expect(carla.getByRole('main')).toContainText('Administrador');
    await expect(carla.getByRole('button', { name: 'Alterar nome' })).toBeHidden();
    expect(await attempt()).toEqual([403, 'authorization.permission_denied']);
    await section(carla, 'Auditoria').click();
    // A própria promoção está lá, feita por outra pessoa, sobre ela.
    await expect(sentences(carla).first()).toHaveText(
      `${BRUNO.name} alterou o papel de uma pessoa, de Membro para Administrador`,
    );
    await expect(events(carla).first()).toContainText(`Membro: ${CARLA.name}`);

    await changeMemberRole(page, organization.id, carlaId, 'MEMBER');
    await carla.goto(auditOf(organization.id));
    await expect(heading(carla)).toHaveText('Seu papel não dá acesso à auditoria');
    await expect(section(carla, 'Auditoria')).toHaveCount(0);
    expect((await carla.request.get(`${apiOf(organization.id)}/audit`)).status()).toBe(403);
    await carla.goto(settingsOf(organization.id));
    await expect(heading(carla)).toHaveText('Seu papel não dá acesso às configurações');
    expect(await attempt()).toEqual([403, 'authorization.permission_denied']);
    expect(await storedName(page)).not.toBe('Nome que ninguém autorizou');
  } finally {
    await carlas.close();
  }
});

test('the organization gets its name back and is left without active projects', async ({
  page,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page, BRUNO);
  await page.goto(settingsOf(organization.id));
  await page.getByRole('button', { name: 'Alterar nome' }).click();

  await save(page, LABORATORY_NAME);

  await expect(eyebrow(page)).toHaveText(LABORATORY_NAME);
  await leaveAsFound(page, organization.id);
});
