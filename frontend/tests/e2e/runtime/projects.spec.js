/**
 * The projects of an organization, end to end, on the built interface served by the real
 * application with the real identity provider: an owner creates a project and the application
 * counts it in the plan, two tabs edit the same project and the second one is told, a member is
 * added to a project and removed from it, the application refuses the project that would exceed
 * the plan, and archiving gives the slot back. Nothing is simulated.
 *
 * The other projects prove what the pages do with each answer; these scenarios prove that the
 * pages and the application agree: the version the page sends is the one the application
 * compares, a refused change overwrites nothing, the limit on screen is the one the application
 * enforces, and who sees a project is who the application says participates in it.
 *
 * Preconditions: the environment is up and NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js).
 *
 * Data: one organization owned by Bruno, created by the first run on an environment and found
 * again by its identifier prefix on later runs, so a run does not spend the limit of creations
 * the application allows a person; Bruno creates no other organization in this project, so that
 * limit is not shared with the other files. Carla is invited to it once, as Membro, and stays.
 * A project is never deleted, so each run leaves its projects archived, where they do not count
 * in the plan: the list of this organization grows by a few archived projects per run, which is
 * its nature. A run that was interrupted is put right by the next one, through the contract,
 * before the first scenario. The creation limit is a production value this file does not relax: a
 * first run that finds it spent reports every scenario as skipped, never as passed.
 *
 * The scenarios run in order and share what the first ones produce, as the story does.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  archiveProject,
  createOrganizationWithinLimit,
  createProject,
  csrfHeader,
  issueInvitation,
  listMembers,
  listOrganizations,
  listProjects,
  readProject,
} from '../support/runtime-api.js';
import { BRUNO, CARLA, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

/** The identifier prefix of the organization these scenarios use, on every run. */
const LABORATORY_SLUG = 'laboratorio-de-projetos-';

/** How many active projects the FREE plan allows (the plan catalog of the application). */
const FREE_LIMIT = 5;

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** @type {{ id: string, name: string } | undefined} the project the first scenario creates */
let project;

const NEEDS_PROJECT = 'Needs the project created by the first scenario of this run.';
const LIMIT_SPENT =
  'No organization of an earlier run exists, and the creation limit of this person is spent.';

const projectsOf = (id) => `/projects?organization=${id}`;
const projectOf = (id, projectId) => `/project?organization=${id}&project=${projectId}`;
const projectList = (page) => page.getByRole('list', { name: 'Projetos', exact: true });
const participantList = (page) => page.getByRole('list', { name: 'Participantes do projeto' });
const entry = (list, text) => list.getByRole('listitem').filter({ hasText: text });
const usageFigure = (page) => page.locator('.nx-usage__figure');
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });
const title = (page) => page.getByRole('heading', { level: 1 });

/**
 * The organization of these scenarios: the one a previous run created, or a new one.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @returns {Promise<{ id: string, name: string } | null>} null when there is none and the
 *   application does not let this person create one now
 */
async function laboratory(page) {
  const existing = (await listOrganizations(page)).find(
    ({ slug, role, status }) =>
      slug.startsWith(LABORATORY_SLUG) && role === 'OWNER' && status === 'ACTIVE',
  );
  return (
    existing ??
    createOrganizationWithinLimit(page, {
      name: 'Laboratório de Projetos',
      slug: `${LABORATORY_SLUG}${RUN}`,
    })
  );
}

/** The active projects of the organization, as the application lists them. */
async function activeProjects(page, tenantId) {
  return (await listProjects(page, tenantId)).filter(({ status }) => status === 'ACTIVE');
}

/**
 * Puts the organization as a run should find it: no active project, so the whole plan is free.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {string} tenantId the organization
 * @returns {Promise<void>}
 */
async function leaveAsFound(page, tenantId) {
  for (const { id } of await activeProjects(page, tenantId)) {
    await archiveProject(page, tenantId, id);
  }
}

/**
 * Makes Carla a member of the organization, with the role of Membro, unless she already is.
 *
 * She accepts on the invitation page with her own account, as any invited person does: the
 * application only lets the person an invitation was sent to accept it.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {import('@playwright/test').Browser} browser where Carla's own session is opened
 * @param {string} tenantId the organization
 * @returns {Promise<void>}
 */
async function withCarlaAsMember(page, browser, tenantId) {
  const members = await listMembers(page, tenantId);
  if (members.some(({ displayName }) => displayName === CARLA.name)) {
    return;
  }
  const token = await issueInvitation(page, tenantId, { email: CARLA.email, role: 'MEMBER' });
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    await carla.goto(`/invitation#token=${token}`);
    await carla.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(carla).toHaveURL(`/overview?organization=${tenantId}`);
  } finally {
    await carlas.close();
  }
}

/**
 * Creates a project in the dialog of the projects page.
 *
 * @param {import('@playwright/test').Page} page the projects page, as somebody who may create
 * @param {{ name: string, description?: string }} what the fields to fill
 * @returns {Promise<void>} resolves once the form was sent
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
  organization = (await laboratory(page)) ?? undefined;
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

  // The page is delivered by the application, under the policy of every other page.
  const answer = await page.goto(projectsOf(organization.id));
  expect(answer?.status()).toBe(200);
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(title(page)).toHaveText('Projetos');
  await expect(page).toHaveTitle(`Projetos · ${organization.name} · Nexus`);

  // The plan is the one every organization starts on, with every slot free.
  await expect(usageFigure(page)).toHaveText(`0 de ${FREE_LIMIT} projetos ativos`);
  await expect(page.getByRole('region', { name: 'Uso do plano' })).toContainText('Plano FREE');
  await expectAccessible(page);

  const name = `Portal do cliente ${RUN}`;
  await createOnThePage(page, {
    name: `  ${name}  `,
    description: 'Criado pela jornada de projetos.',
  });

  // The project is the first of the list, and the usage was read again from the application.
  await expect(toast(page, 'Projeto criado')).toBeVisible();
  await expect(page.locator('.modal')).toHaveCount(0);
  const created = projectList(page).getByRole('listitem').first();
  await expect(created).toContainText(name);
  await expect(created).toContainText('Ativo');
  await expect(usageFigure(page)).toHaveText(`1 de ${FREE_LIMIT} projetos ativos`);

  // What the form sent is what was typed, without the spaces around it, and it was sent once.
  expect(creations).toHaveLength(1);
  expect(creations[0].postDataJSON()).toEqual({
    name,
    description: 'Criado pela jornada de projetos.',
  });
  expect(await page.evaluate(() => window.localStorage.length + window.sessionStorage.length)).toBe(
    0,
  );
  console.expectClean();

  // The application has it, active, and the link of the list is its address.
  const stored = (await activeProjects(page, organization.id)).find((one) => one.name === name);
  expect(stored).toBeDefined();
  await created.getByRole('link', { name }).click();
  await expect(page).toHaveURL(projectOf(organization.id, stored.id));
  await expect(title(page)).toHaveText(name);
  // Who creates a project participates in it.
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
  /** @type {number[]} the status of every answer to a change this tab sent */
  const answers = [];
  other.on('response', (response) => {
    if (response.request().method() === 'PATCH') {
      answers.push(response.status());
    }
  });

  // Both open the form on the same version.
  await page.getByRole('button', { name: 'Editar' }).click();
  await other.getByRole('button', { name: 'Editar' }).click();
  const first = `Portal revisado ${RUN}`;
  const second = `Portal renomeado ${RUN}`;
  await dialog(page).getByLabel('Nome').fill(first);
  await dialog(other).getByLabel('Nome').fill(second);

  // The first tab saves.
  await dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(page, 'Projeto atualizado')).toBeVisible();
  await expect(title(page)).toHaveText(first);

  // The second one saves on the version it opened: the application refuses, the page keeps what
  // was typed and shows what the project is now.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(dialog(other).getByRole('alert')).toContainText(
    'O projeto mudou enquanto você editava',
  );
  await expect(dialog(other).getByLabel('Nome')).toHaveValue(second);
  const notice = dialog(other).locator('.nx-version-notice');
  await expect(notice.locator('dt')).toHaveText(['Nome atual']);
  await expect(notice.locator('dd')).toHaveText([first]);
  await expect(title(other)).toHaveText(first);
  // Nothing was overwritten: the application still has what the first tab saved.
  expect((await readProject(other, organization.id, project.id)).project.name).toBe(first);
  expect(answers).toEqual([412]);
  await expectAccessible(other);

  // Only the second save, made after seeing the other name, replaces it.
  await dialog(other).getByRole('button', { name: 'Salvar alterações' }).click();
  await expect(toast(other, 'Projeto atualizado')).toBeVisible();
  await expect(title(other)).toHaveText(second);
  expect(answers).toEqual([412, 200]);
  expect((await readProject(other, organization.id, project.id)).project.name).toBe(second);

  // The first tab finds the new name when it reads the project again.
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

    // A member of the organization who participates in no project of it is answered none: the
    // address of the project looks like one that names no project.
    await carla.goto(address);
    await expect(title(carla)).toHaveText('Não encontramos este projeto');
    expect((await readProject(carla, organization.id, project.id)).status).toBe(404);

    // The owner adds her on the page of the project.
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

    // She finds it in her list, with nothing to create, and reads it without any change offered.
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
    console.expectClean();
    await expectAccessible(carla);

    // What the page does not offer, the application refuses: the rule is not in the interface.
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

    // The owner removes her from the project, and only from it.
    await page.getByRole('button', { name: `Remover ${CARLA.name}` }).click();
    await expect(dialog(page)).toHaveAccessibleName(`Remover ${CARLA.name} do projeto?`);
    await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();
    await expect(toast(page, 'Participante removido')).toBeVisible();
    await expect(participantList(page).getByRole('listitem')).toHaveCount(1);

    // For her the project is gone at once, and the organization is not.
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
  // The plan is filled through the contract: what this scenario is about is the next project.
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

  // The page still offers the creation, because only the application knows the count at the
  // moment of the change; the application refuses, and the page explains where it happened.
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

  // Nothing was created.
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
  await dialog(page).getByRole('button', { name: 'Arquivar projeto' }).click();

  // Read-only on the page, and for the application.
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

  // The slot is free again, and the application accepts the project it refused before.
  await page.goto(projectsOf(organization.id));
  await expect(usageFigure(page)).toHaveText(`${FREE_LIMIT - 1} de ${FREE_LIMIT} projetos ativos`);
  await expect(entry(projectList(page), project.name)).toContainText('Arquivado');
  await createOnThePage(page, { name: `Projeto na vaga liberada ${RUN}` });
  await expect(toast(page, 'Projeto criado')).toBeVisible();
  await expect(usageFigure(page)).toHaveText(`${FREE_LIMIT} de ${FREE_LIMIT} projetos ativos`);

  // The run gives back every slot it used.
  await leaveAsFound(page, organization.id);
  expect(await activeProjects(page, organization.id)).toEqual([]);
});
