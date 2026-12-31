/**
 * Os projetos de uma organização, de ponta a ponta, na interface de build servida pela aplicação
 * real com o provedor de identidade real: um proprietário cria um projeto e a aplicação o conta no
 * plano, duas abas editam o mesmo projeto e a segunda é avisada, uma pessoa entra no projeto e sai
 * dele, a aplicação recusa o projeto que passaria do plano, o arquivamento devolve a vaga, e o
 * histórico conta tudo isso na ordem em que aconteceu. Nada é simulado.
 *
 * As outras suítes provam o que as páginas fazem com cada resposta; estes cenários provam que as
 * páginas e a aplicação concordam: a versão que a página envia é a que a aplicação compara, uma
 * mudança recusada não sobrescreve nada, o limite na tela é o que a aplicação impõe, e vê um
 * projeto quem a aplicação diz que participa dele.
 *
 * Precondições: o ambiente está no ar e NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js).
 *
 * Dados: a organização de ../support/runtime-laboratory.js, que toda execução reencontra e deixa
 * sem projetos ativos.
 *
 * Os cenários rodam em ordem e aproveitam o que os primeiros produzem, como a história.
 */
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { pressToClose } from '../support/dialogs.js';
import {
  createProject,
  csrfHeader,
  listMembers,
  listProjects,
  readProject,
} from '../support/runtime-api.js';
import {
  LIMIT_SPENT,
  activeProjects,
  laboratory,
  leaveAsFound,
  withCarlaAsMember,
} from '../support/runtime-laboratory.js';
import { BRUNO, CARLA, signIn } from '../support/sign-in.js';
import { expect, test } from '../support/test.js';

test.describe.configure({ mode: 'serial' });

/** O que distingue os dados desta execução dos de qualquer outra. */
const RUN = Date.now().toString(36);

/** Quantos projetos ativos o plano FREE permite (o catálogo de planos da aplicação). */
const FREE_LIMIT = 5;

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** @type {{ id: string, name: string } | undefined} o projeto que o primeiro cenário cria */
let project;

const NEEDS_PROJECT = 'Needs the project created by the first scenario of this run.';

const projectsOf = (id) => `/projects?organization=${id}`;
const projectOf = (id, projectId) => `/project?organization=${id}&project=${projectId}`;
const projectList = (page) => page.getByRole('list', { name: 'Projetos', exact: true });
const participantList = (page) => page.getByRole('list', { name: 'Participantes do projeto' });
const historyList = (page) => page.getByRole('list', { name: 'Histórico do projeto' });
const entry = (list, text) => list.getByRole('listitem').filter({ hasText: text });
const usageFigure = (page) => page.locator('.nx-usage__figure');
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });
const title = (page) => page.getByRole('heading', { level: 1 });

/**
 * Cria um projeto no diálogo da página de projetos.
 *
 * @param {import('@playwright/test').Page} page a página de projetos, com a sessão de quem pode
 *   criar
 * @param {{ name: string, description?: string }} what os campos a preencher
 * @returns {Promise<void>} resolve depois que o formulário foi enviado
 */
async function createOnThePage(page, { name, description = '' }) {
  await page.getByRole('button', { name: 'Novo projeto' }).first().click();
  await dialog(page).getByLabel('Nome').fill(name);
  await dialog(page).getByLabel('Descrição (opcional)').fill(description);
  await dialog(page).getByRole('button', { name: 'Criar projeto' }).click();
}

test('an owner creates a project on the page, and the application counts it in the plan', async ({
  page,
  browser,
}) => {
  await signIn(page, BRUNO);
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  await leaveAsFound(page, organization.id);
  await withCarlaAsMember(page, browser, organization.id);
  const console = watchConsole(page);
  /** @type {import('@playwright/test').Request[]} */
  const creations = [];
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/projects')) {
      creations.push(request);
    }
  });

  // A página é entregue pela aplicação, sob a política de todas as outras.
  const answer = await page.goto(projectsOf(organization.id));
  expect(answer?.status()).toBe(200);
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(title(page)).toHaveText('Projetos');
  await expect(page).toHaveTitle(`Projetos · ${organization.name} · Nexus`);

  // O plano é o de toda organização nova, com todas as vagas livres.
  await expect(usageFigure(page)).toHaveText(`0 de ${FREE_LIMIT} projetos ativos`);
  await expect(page.getByRole('region', { name: 'Uso do plano' })).toContainText('Plano FREE');
  await expectAccessible(page);

  const name = `Portal do cliente ${RUN}`;
  await createOnThePage(page, {
    name: `  ${name}  `,
    description: 'Criado pela jornada de projetos.',
  });

  // O projeto é o primeiro da lista, e o consumo foi lido de novo da aplicação.
  await expect(toast(page, 'Projeto criado')).toBeVisible();
  await expect(page.locator('.modal')).toHaveCount(0);
  const created = projectList(page).getByRole('listitem').first();
  await expect(created).toContainText(name);
  await expect(created).toContainText('Ativo');
  await expect(usageFigure(page)).toHaveText(`1 de ${FREE_LIMIT} projetos ativos`);

  // O formulário enviou o que foi digitado, sem os espaços em volta, e uma vez só.
  expect(creations).toHaveLength(1);
  expect(creations[0].postDataJSON()).toEqual({
    name,
    description: 'Criado pela jornada de projetos.',
  });
  expect(await page.evaluate(() => window.localStorage.length + window.sessionStorage.length)).toBe(
    0,
  );
  console.expectClean();

  // A aplicação o tem, ativo, e o link da lista é o endereço dele.
  const stored = (await activeProjects(page, organization.id)).find((one) => one.name === name);
  expect(stored).toBeDefined();
  await created.getByRole('link', { name }).click();
  await expect(page).toHaveURL(projectOf(organization.id, stored.id));
  await expect(title(page)).toHaveText(name);
  // Quem cria um projeto participa dele.
  await expect(entry(participantList(page), BRUNO.name)).toContainText('Você');
  await expectAccessible(page);
  project = { id: stored.id, name };
});

test('two tabs edit the same project: the second is told, keeps its text and decides again', async ({
  page,
  context,
}) => {
  test.skip(!organization || !project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const address = projectOf(organization.id, project.id);
  const other = await context.newPage();
  await page.goto(address);
  await other.goto(address);
  await expect(title(page)).toHaveText(project.name);
  await expect(title(other)).toHaveText(project.name);
  /** @type {number[]} o status de cada resposta a uma mudança que esta aba enviou */
  const answers = [];
  other.on('response', (response) => {
    if (response.request().method() === 'PATCH') {
      answers.push(response.status());
    }
  });

  // As duas abrem o formulário na mesma versão.
  await page.getByRole('button', { name: 'Editar' }).click();
  await other.getByRole('button', { name: 'Editar' }).click();
  const first = `Portal revisado ${RUN}`;
  const second = `Portal renomeado ${RUN}`;
  await dialog(page).getByLabel('Nome').fill(first);
  await dialog(other).getByLabel('Nome').fill(second);

  // A primeira aba salva.
  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(page, 'Projeto atualizado')).toBeVisible();
  await expect(title(page)).toHaveText(first);

  // A segunda salva sobre a versão que abriu: a aplicação recusa, a página guarda o que foi
  // digitado e mostra como o projeto está agora.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(dialog(other).getByRole('alert')).toContainText(
    'O projeto mudou enquanto você editava',
  );
  await expect(dialog(other).getByLabel('Nome')).toHaveValue(second);
  const notice = dialog(other).locator('.nx-version-notice');
  await expect(notice.locator('dt')).toHaveText(['Nome atual']);
  await expect(notice.locator('dd')).toHaveText([first]);
  await expect(title(other)).toHaveText(first);
  // Nada foi sobrescrito: a aplicação ainda tem o que a primeira aba salvou.
  expect((await readProject(other, organization.id, project.id)).project.name).toBe(first);
  expect(answers).toEqual([412]);
  await expectAccessible(other);

  // Só o segundo envio, feito depois de ver o outro nome, o substitui.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(other, 'Projeto atualizado')).toBeVisible();
  await expect(title(other)).toHaveText(second);
  expect(answers).toEqual([412, 200]);
  expect((await readProject(other, organization.id, project.id)).project.name).toBe(second);

  // A primeira aba encontra o novo nome quando lê o projeto de novo.
  await page.reload();
  await expect(title(page)).toHaveText(second);
  project = { ...project, name: second };
  await other.close();
});

test('a member added to a project finds it and only reads it; removed, she loses it at once', async ({
  page,
  browser,
}) => {
  test.skip(!organization || !project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const address = projectOf(organization.id, project.id);
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);

    // Para um membro da organização que não participa do projeto, ele não existe: o endereço
    // responde como um que não nomeia projeto nenhum.
    await carla.goto(address);
    await expect(title(carla)).toHaveText('Não encontramos este projeto');
    expect((await readProject(carla, organization.id, project.id)).status).toBe(404);

    // O proprietário a adiciona na página do projeto.
    await page.goto(address);
    await page.getByRole('button', { name: 'Adicionar participantes' }).click();
    await expect(dialog(page)).toHaveAccessibleName(`Adicionar participantes a ${project.name}`);
    await dialog(page)
      .getByRole('button', { name: `Adicionar ${CARLA.name}` })
      .click();
    await expect(dialog(page)).toContainText(`${CARLA.name} agora participa de ${project.name}.`);
    await dialog(page).getByRole('button', { name: 'Concluir' }).click();
    await expect(entry(participantList(page), CARLA.name)).toBeVisible();
    await expect(participantList(page).getByRole('listitem')).toHaveCount(2);

    // Ela o encontra na sua lista, sem nada para criar, e o lê sem que nenhuma mudança seja
    // oferecida.
    const console = watchConsole(carla);
    await carla.goto(projectsOf(organization.id));
    await expect(entry(projectList(carla), project.name)).toBeVisible();
    await expect(carla.getByRole('button', { name: 'Novo projeto' })).toHaveCount(0);
    await entry(projectList(carla), project.name).getByRole('link').click();
    await expect(carla).toHaveURL(address);
    await expect(title(carla)).toHaveText(project.name);
    await expect(entry(participantList(carla), CARLA.name)).toContainText('Você');
    await expect(entry(participantList(carla), BRUNO.name)).toBeVisible();
    await expect(carla.getByRole('main').getByRole('button')).toHaveCount(0);
    // O papel dela não lê histórico: a página nem mostra a seção, e a aplicação recusa a rota.
    await expect(carla.getByRole('heading', { name: 'Histórico' })).toHaveCount(0);
    const history = await carla.request.get(
      `/app/api/v1/organizations/${organization.id}/projects/${project.id}/history`,
    );
    expect(history.status()).toBe(403);
    expect((await history.json()).code).toBe('authorization.permission_denied');
    console.expectClean();
    await expectAccessible(carla);

    // O que a página não oferece, a aplicação recusa: a regra não está na interface.
    const { etag } = await readProject(carla, organization.id, project.id);
    const refused = await carla.request.patch(
      `/app/api/v1/organizations/${organization.id}/projects/${project.id}`,
      {
        headers: { ...(await csrfHeader(carla)), 'If-Match': etag ?? '' },
        data: { name: 'Alterado por quem só lê' },
      },
    );
    expect(refused.status()).toBe(403);
    expect((await refused.json()).code).toBe('authorization.permission_denied');

    // O proprietário a remove do projeto, e só dele.
    await page.getByRole('button', { name: `Remover ${CARLA.name}` }).click();
    await expect(dialog(page)).toHaveAccessibleName(`Remover ${CARLA.name} do projeto?`);
    await pressToClose(dialog(page), 'Remover do projeto');
    await expect(toast(page, 'Participante removido')).toBeVisible();
    await expect(participantList(page).getByRole('listitem')).toHaveCount(1);

    // Para ela o projeto some na hora, e a organização não.
    await carla.reload();
    await expect(title(carla)).toHaveText('Não encontramos este projeto');
    await carla.goto(projectsOf(organization.id));
    await expect(title(carla)).toHaveText('Projetos');
    await expect(entry(projectList(carla), project.name)).toHaveCount(0);
    expect(
      (await listMembers(page, organization.id)).map(({ displayName }) => displayName),
    ).toContain(CARLA.name);
  } finally {
    await carlas.close();
  }
});

test('the application refuses the project that would exceed the plan, and the page says why', async ({
  page,
}) => {
  test.skip(!organization || !project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  // O plano é preenchido pelo contrato: o assunto deste cenário é o projeto seguinte.
  const active = await activeProjects(page, organization.id);
  for (let slot = active.length; slot < FREE_LIMIT; slot += 1) {
    await createProject(page, organization.id, { name: `Vaga ${slot + 1} ${RUN}` });
  }

  await page.goto(projectsOf(organization.id));
  await expect(usageFigure(page)).toHaveText(`${FREE_LIMIT} de ${FREE_LIMIT} projetos ativos`);
  await expect(page.getByRole('region', { name: 'Uso do plano' })).toContainText(
    'O limite de projetos ativos do plano foi atingido.',
  );
  await expectAccessible(page);

  // A página ainda oferece a criação, porque só a aplicação sabe a contagem no momento da mudança;
  // a aplicação recusa, e a página explica onde aconteceu.
  const answered = page.waitForResponse(
    (response) => response.request().method() === 'POST' && response.url().endsWith('/projects'),
  );
  await createOnThePage(page, { name: `Projeto além do limite ${RUN}` });
  const answer = await answered;
  expect(answer.status()).toBe(409);
  expect((await answer.json()).code).toBe('entitlements.quota_exceeded');
  await expect(dialog(page).getByRole('alert')).toContainText(
    'O plano não tem vaga para outro projeto ativo',
  );
  await expect(dialog(page).getByLabel('Nome')).toHaveValue(`Projeto além do limite ${RUN}`);
  await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

  // Nada foi criado.
  const after = await listProjects(page, organization.id);
  expect(after.filter(({ status }) => status === 'ACTIVE')).toHaveLength(FREE_LIMIT);
  expect(after.map(({ name }) => name)).not.toContain(`Projeto além do limite ${RUN}`);
});

test('archiving makes the project read-only and gives its slot back to the plan', async ({
  page,
}) => {
  test.skip(!organization || !project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const console = watchConsole(page);
  await page.goto(projectOf(organization.id, project.id));
  await expect(title(page)).toHaveText(project.name);

  await page.getByRole('button', { name: 'Arquivar', exact: true }).click();
  await expect(dialog(page)).toHaveAccessibleName(`Arquivar o projeto ${project.name}?`);
  await expect(dialog(page)).toContainText('O arquivamento não pode ser desfeito.');
  await pressToClose(dialog(page), 'Arquivar projeto');

  // Só leitura na página, e para a aplicação.
  await expect(toast(page, 'Projeto arquivado')).toBeVisible();
  await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Editar' })).toBeHidden();
  await expect(page.getByRole('button', { name: 'Adicionar participantes' })).toBeHidden();
  console.expectClean();
  const { etag, project: stored } = await readProject(page, organization.id, project.id);
  expect(stored.status).toBe('ARCHIVED');
  const refused = await page.request.patch(
    `/app/api/v1/organizations/${organization.id}/projects/${project.id}`,
    {
      headers: { ...(await csrfHeader(page)), 'If-Match': etag ?? '' },
      data: { name: 'Alterado depois de arquivado' },
    },
  );
  expect(refused.status()).toBe(409);
  expect((await refused.json()).code).toBe('project.archived');

  // A vaga está livre de novo, e a aplicação aceita o projeto que recusou antes.
  await page.goto(projectsOf(organization.id));
  await expect(usageFigure(page)).toHaveText(`${FREE_LIMIT - 1} de ${FREE_LIMIT} projetos ativos`);
  await expect(entry(projectList(page), project.name)).toContainText('Arquivado');
  await createOnThePage(page, { name: `Projeto na vaga liberada ${RUN}` });
  await expect(toast(page, 'Projeto criado')).toBeVisible();
  await expect(usageFigure(page)).toHaveText(`${FREE_LIMIT} de ${FREE_LIMIT} projetos ativos`);

  // A execução devolve toda vaga que usou.
  await leaveAsFound(page, organization.id);
  expect(await activeProjects(page, organization.id)).toEqual([]);
});

test('the history tells, in order and by name, what the other scenarios did to the project', async ({
  page,
}) => {
  test.skip(!organization || !project, NEEDS_PROJECT);
  await signIn(page, BRUNO);
  const console = watchConsole(page);
  await page.goto(projectOf(organization.id, project.id));

  // O projeto está arquivado, e o histórico continua legível, da criação ao arquivamento.
  await expect(historyList(page).locator('.nx-activity__text')).toHaveText([
    'Você criou o projeto',
    'Você editou o nome ou a descrição',
    'Você editou o nome ou a descrição',
    `Você adicionou ${CARLA.name} ao projeto`,
    `Você retirou ${CARLA.name} do projeto`,
    'Você arquivou o projeto',
  ]);
  await expectAccessible(page);
  console.expectClean();

  // A tela mostra o que a aplicação respondeu: a recusa por versão não virou registro, e as datas
  // só avançam.
  const answer = await page.request.get(
    `/app/api/v1/organizations/${organization.id}/projects/${project.id}/history`,
  );
  expect(answer.status()).toBe(200);
  const { items, nextCursor } = await answer.json();
  expect(items.map(({ action }) => action)).toEqual([
    'project.created',
    'project.updated',
    'project.updated',
    'project.member_assigned',
    'project.member_unassigned',
    'project.archived',
  ]);
  const instants = items.map(({ occurredAt }) => Date.parse(occurredAt));
  expect(instants).toEqual([...instants].sort((one, other) => one - other));
  expect(nextCursor).toBeNull();
});
