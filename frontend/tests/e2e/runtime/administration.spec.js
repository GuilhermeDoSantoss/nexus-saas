/**
 * The settings and the audit trail of an organization, end to end, on the built interface served
 * by the real application with the real identity provider: an owner changes the name, a second tab
 * on the older version is told instead of overwriting it, both changes are in the trail without
 * the names in them, the filters and the pages of the trail are the ones the application answers,
 * and who reads what follows the role. Nothing is simulated.
 *
 * The other projects prove what the pages do with each answer; these scenarios prove that the
 * pages and the application agree: the version of an organization, the instants a day of the
 * person becomes, the filters, the cursor bound to them, and the identifiers the pages take from
 * an event to ask for the history of its item.
 *
 * Preconditions and data: the ones of ./overview.spec.js. The organization gets its name back at
 * the end. The scenarios run in order and share what the first ones produce.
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

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

/** The name the organization has between runs (../support/runtime-laboratory.js). */
const LABORATORY_NAME = 'Laboratório de Projetos';

/** One more task than a page of the trail holds, so its history has a second page. */
const TASKS = 26;

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** @type {string | undefined} Carla in the application */
let carlaId;

/** @type {{ id: string, name: string } | undefined} the project whose history is read */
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

/** Types a name in the open dialog and saves it. */
async function save(page, name) {
  await dialog(page).getByLabel('Nome', { exact: true }).fill(name);
  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
}

/** The name the application has for the organization now. */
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
  /** @type {number[]} the status of every answer to a change the second tab sent */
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

  // The first tab saves, and everything on it that names the organization follows.
  const first = `Laboratório revisado ${RUN}`;
  const second = `Laboratório renomeado ${RUN}`;
  await save(page, first);
  await expect(dialog(page)).toHaveCount(0);
  await expect(eyebrow(page)).toHaveText(first);
  await expect(page.getByRole('banner')).toContainText(first);
  await expectAccessible(page);

  // The second one saves on the version it opened: refused, and it shows the name in force.
  await save(other, second);
  await expect(dialog(other)).toContainText('Nome atual');
  await expect(dialog(other)).toContainText(first);
  await expect(dialog(other).getByLabel('Nome', { exact: true })).toHaveValue(second);
  expect(await storedName(other)).toBe(first);

  // Only the second save, made after seeing the other name, replaces it.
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

  // By type: only tasks, page by page, with the cursor of the application.
  await filters(page).getByLabel('Recurso').selectOption({ label: 'Tarefas' });
  await filters(page).getByLabel('Ação').selectOption({ label: 'Tarefa criada' });
  await filters(page).getByRole('button', { name: 'Filtrar' }).click();
  await expect(sentences(page)).toHaveText(Array(25).fill('Você criou uma tarefa'));
  const newest = await events(page).first().getByRole('link').getAttribute('href');
  await page.getByRole('button', { name: 'Próxima' }).click();
  await expect(page.getByRole('main')).toContainText('Página 2');
  await expect(sentences(page).first()).toHaveText('Você criou uma tarefa');
  expect(await events(page).first().getByRole('link').getAttribute('href')).not.toBe(newest);

  // By day, as the person counts days: today has them, tomorrow has none.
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
  // A period that ended yesterday has none of what this run created, whatever else it finds.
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

  // The history of one item, by the identifier the event carries.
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
    /** What the application answers to a change of name that Carla sends, page or no page. */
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
    // The promotion itself is there, made by somebody else, on her.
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
