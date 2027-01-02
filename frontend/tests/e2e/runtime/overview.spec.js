/**
 * A visão geral de uma organização, de ponta a ponta, na interface construída e servida pela
 * aplicação real com o provedor de identidade real: os números na página são os do trabalho que foi
 * preparado de verdade, cada papel lê o que a aplicação o deixa ler, e um atalho leva a uma criação
 * que os números depois contam. Nada é simulado.
 *
 * Os outros projetos provam o que a página desenha a partir de cada resposta; estes cenários provam
 * que a resposta está certa: quais tarefas estão atrasadas no calendário da própria pessoa, o que
 * um projeto arquivado tira dos números, e que quem participa de um projeto não é informado de nada
 * sobre outro. O primeiro acesso é provado onde uma organização é criada (./onboarding.spec.js).
 *
 * Pré-condições: o ambiente está no ar e NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js).
 *
 * Dados: a organização de ../support/runtime-laboratory.js, com os projetos desta execução,
 * arquivados pelo último cenário ou, depois de uma interrupção, pela execução seguinte.
 *
 * Os cenários rodam em ordem e compartilham o que o primeiro prepara.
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

/** O que distingue os dados desta execução dos dados de todas as outras. */
const RUN = Date.now().toString(36);

const NEEDS_WORK = 'Needs the projects and tasks set up by the first scenario of this run.';

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** Verdadeiro depois que os projetos e as tarefas desta execução existem. */
let ready = false;

/** O cartão dos números, nomeado pelo que eles cobrem para a pessoa. */
const numbers = (page) =>
  page.getByRole('region', { name: /^Números (da organização|dos seus projetos)$/ });
const progress = (page) => page.getByRole('region', { name: 'Andamento das tarefas' });

/** O valor mostrado sob um rótulo, como texto. */
const number = (page, label) =>
  numbers(page)
    .locator('.nx-stats__item')
    .filter({ has: page.getByText(label, { exact: true }) })
    .locator('.nx-stats__value');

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

/** Cria uma tarefa e a leva pelos passos dados, cada um uma mudança própria. */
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
  // A Carla participa só do primeiro projeto.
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
  // Um projeto arquivado, com uma tarefa atrasada que não conta mais em lugar nenhum.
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
  // O que isto conta é a primeira página da lista: basta enquanto o laboratório é pequeno.
  if (archived < 25) {
    await expect(numbers(page)).toContainText(
      archived === 1 ? 'Mais 1 arquivado' : `Mais ${archived} arquivados`,
    );
  }
  // Duas a fazer, uma em andamento, uma bloqueada.
  await expect(number(page, 'Tarefas pendentes')).toHaveText('4');
  // As que venceram ontem e continuam em aberto: nem a que vence hoje, nem a terminada, nem a
  // cancelada, nem a do projeto arquivado.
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

  // O evento mais novo é a última coisa feita, e leva ao projeto que ele nomeia.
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
  // A tarefa bloqueada e a cancelada pertencem a um projeto de que ela não é informada.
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

  // O que a página não pede, a aplicação recusa: a regra não está na interface.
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

  // Nada desta execução fica ativo para os outros arquivos.
  await leaveAsFound(page, organization.id);
  await page.reload();
  await expect(number(page, 'Projetos ativos')).toHaveText('0');
  await expect(number(page, 'Tarefas pendentes')).toHaveText('0');
  await expect(progress(page)).toContainText('Nenhuma tarefa para acompanhar nos projetos ativos.');
});
