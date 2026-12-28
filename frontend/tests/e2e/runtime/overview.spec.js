/**
 * The overview of an organization, end to end, on the built interface served by the real
 * application with the real identity provider: the numbers on the page are the ones of the work
 * that was really set up, each role reads what the application lets it read, and a shortcut
 * leads to a creation the numbers then count. Nothing is simulated.
 *
 * The other projects prove what the page draws from each answer; these scenarios prove that the
 * answer is right: which tasks are late on the person's own calendar, what an archived project
 * takes out of the numbers, and that whoever participates in one project is told nothing about
 * another. The first access is proven where an organization is created (./onboarding.spec.js).
 *
 * Preconditions: the environment is up and NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js).
 *
 * Data: the organization of ../support/runtime-laboratory.js, with the projects of this run,
 * archived by the last scenario or, after an interruption, by the next run.
 *
 * The scenarios run in order and share what the first one sets up.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  addParticipant,
  archiveProject,
  changeTask,
  createProject,
  createTask,
  listMembers,
  listProjects,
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

const NEEDS_WORK = 'Needs the projects and tasks set up by the first scenario of this run.';

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** True once the projects and the tasks of this run exist. */
let ready = false;

/** The card of the numbers, named by what they cover for the person. */
const numbers = (page) =>
  page.getByRole('region', { name: /^Números (da organização|dos seus projetos)$/ });
const progress = (page) => page.getByRole('region', { name: 'Andamento das tarefas' });

/** The value shown under a label, as text. */
const number = (page, label) =>
  numbers(page)
    .locator('.nx-stats__item')
    .filter({ has: page.getByText(label, { exact: true }) })
    .locator('.nx-stats__value');

/** The calendar day `days` after today where the browser is, as the contract writes it. */
const dayFromNow = (page, days) =>
  page.evaluate((offset) => {
    const date = new Date();
    date.setDate(date.getDate() + offset);
    const two = (part) => String(part).padStart(2, '0');
    return `${date.getFullYear()}-${two(date.getMonth() + 1)}-${two(date.getDate())}`;
  }, days);

/** Creates a task and takes it through the steps given, each one a change of its own. */
async function taskIn(page, project, title, { steps = [], dueDate } = {}) {
  const { id } = await createTask(page, organization.id, project.id, {
    title: `${title} ${RUN}`,
    ...(dueDate ? { dueDate } : {}),
  });
  for (const status of steps) {
    const answer = await changeTask(page, organization.id, project.id, id, { status });
    expect(answer.status, `${title}: ${status}`).toBe(200);
  }
}

test('the owner reads the numbers of the whole organization, as the work really is', async ({
  page,
  browser,
}) => {
  await signIn(page, BRUNO);
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  await leaveAsFound(page, organization.id);
  const carlaId = await withCarlaAsMember(page, browser, organization.id);

  const yesterday = await dayFromNow(page, -1);
  const today = await dayFromNow(page, 0);
  // Carla participates in the first project only.
  const shared = await createProject(page, organization.id, { name: `Site novo ${RUN}` });
  await addParticipant(page, organization.id, shared.id, carlaId);
  await taskIn(page, shared, 'Escrever os textos', { dueDate: yesterday });
  await taskIn(page, shared, 'Escolher as fotos', { dueDate: today });
  await taskIn(page, shared, 'Montar as páginas', { steps: ['IN_PROGRESS'], dueDate: yesterday });
  await taskIn(page, shared, 'Definir o endereço', {
    steps: ['IN_PROGRESS', 'DONE'],
    dueDate: yesterday,
  });
  const other = await createProject(page, organization.id, { name: `Contratos ${RUN}` });
  await taskIn(page, other, 'Rever as cláusulas', { steps: ['IN_PROGRESS', 'BLOCKED'] });
  await taskIn(page, other, 'Traduzir o anexo', { steps: ['CANCELED'], dueDate: yesterday });
  // An archived project, with a late task that no longer counts anywhere.
  const closed = await createProject(page, organization.id, { name: `Encerrado ${RUN}` });
  await taskIn(page, closed, 'Fechar o relatório', { dueDate: yesterday });
  await archiveProject(page, organization.id, closed.id);
  ready = true;

  const archived = (await listProjects(page, organization.id)).filter(
    ({ status }) => status === 'ARCHIVED',
  ).length;
  const members = (await listMembers(page, organization.id)).length;
  const console = watchConsole(page);
  await page.goto(`/overview?organization=${organization.id}`);

  await expect(number(page, 'Projetos ativos')).toHaveText('2');
  // The first page of the list is what this counts: enough while the laboratory is small.
  if (archived < 25) {
    await expect(numbers(page)).toContainText(
      archived === 1 ? 'Mais 1 arquivado' : `Mais ${archived} arquivados`,
    );
  }
  // Two to do, one in progress, one blocked.
  await expect(number(page, 'Tarefas pendentes')).toHaveText('4');
  // The ones due yesterday and still open: not the one due today, the finished, the cancelled or
  // the one of the archived project.
  await expect(number(page, 'Tarefas atrasadas')).toHaveText('2');
  await expect(number(page, 'Membros ativos')).toHaveText(String(members));
  await expect(progress(page)).toContainText('1 de 5 tarefas concluídas');
  await expect(progress(page).getByRole('listitem')).toHaveText([
    'Concluídas1',
    'Bloqueadas1',
    'Em andamento1',
    'A fazer2',
  ]);
  await expect(progress(page)).toContainText('1 tarefa cancelada fica fora desta conta.');
  await expect(page.getByRole('region', { name: 'Uso do plano' })).toContainText(
    '2 de 5 projetos ativos',
  );

  // The newest event is the last thing done, and leads to the project it names.
  const events = page.getByRole('region', { name: 'Atividades recentes' }).getByRole('listitem');
  await expect(events).toHaveCount(8);
  await expect(events.first()).toContainText('Você arquivou um projeto');
  await expect(events.first().getByRole('link', { name: 'Abrir projeto' })).toHaveAttribute(
    'href',
    `/project?organization=${organization.id}&project=${closed.id}`,
  );
  await expect(events.nth(1)).toContainText('Você criou uma tarefa');
  console.expectClean();
  await expectAccessible(page);
});

test('a member reads the numbers of the projects she participates in, and no other', async ({
  page,
}) => {
  test.skip(!ready, NEEDS_WORK);
  await signIn(page, CARLA);
  const console = watchConsole(page);
  /** @type {string[]} */
  const asked = [];
  page.on('request', (request) => asked.push(new URL(request.url()).pathname));

  await page.goto(`/overview?organization=${organization.id}`);

  await expect(numbers(page)).toHaveAccessibleName('Números dos seus projetos');
  await expect(numbers(page)).toContainText('De que você participa');
  await expect(number(page, 'Projetos ativos')).toHaveText('1');
  await expect(number(page, 'Tarefas pendentes')).toHaveText('3');
  await expect(number(page, 'Tarefas atrasadas')).toHaveText('2');
  await expect(progress(page)).toContainText('1 de 4 tarefas concluídas');
  // The blocked and the cancelled task belong to a project she is not told about.
  await expect(progress(page).getByRole('listitem')).toHaveText([
    'Concluídas1',
    'Bloqueadas0',
    'Em andamento1',
    'A fazer2',
  ]);
  await expect(progress(page)).not.toContainText('cancelada');
  await expect(page.getByRole('region', { name: 'Atividades recentes' })).toHaveCount(0);
  expect(asked.filter((path) => path.endsWith('/audit'))).toEqual([]);
  console.expectClean();
  await expectAccessible(page);

  // What the page does not ask for, the application refuses: the rule is not in the interface.
  const audit = await page.request.get(`/app/api/v1/organizations/${organization.id}/audit`);
  expect(audit.status()).toBe(403);
});

test('the shortcut creates a project, which the numbers then count', async ({ page }) => {
  test.skip(!ready, NEEDS_WORK);
  await signIn(page, BRUNO);
  await page.goto(`/overview?organization=${organization.id}`);
  await expect(number(page, 'Projetos ativos')).toHaveText('2');

  await page.getByRole('link', { name: 'Novo projeto' }).click();
  const dialog = page.getByRole('dialog', { name: 'Novo projeto' });
  await expect(dialog.getByLabel('Nome')).toBeFocused();
  await dialog.getByLabel('Nome').fill(`Campanha ${RUN}`);
  await dialog.getByRole('button', { name: 'Criar projeto' }).click();
  await expect(page.locator('.toast').filter({ hasText: 'Projeto criado' })).toBeVisible();

  await page
    .getByRole('navigation', { name: 'Seções da organização' })
    .getByRole('link', { name: 'Visão geral' })
    .click();
  await expect(number(page, 'Projetos ativos')).toHaveText('3');
  await expect(page.getByRole('region', { name: 'Uso do plano' })).toContainText(
    '3 de 5 projetos ativos',
  );

  // Nothing of this run stays active for the other files.
  await leaveAsFound(page, organization.id);
  await page.reload();
  await expect(number(page, 'Projetos ativos')).toHaveText('0');
  await expect(number(page, 'Tarefas pendentes')).toHaveText('0');
  await expect(progress(page)).toContainText('Nenhuma tarefa para acompanhar nos projetos ativos.');
});
