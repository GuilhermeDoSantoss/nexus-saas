/**
 * Os projetos de uma organização (`/projects?organization=<id>`): o que cada papel recebe, a lista
 * com os seus estados, o consumo do plano e a criação de um projeto, com as recusas que o contrato
 * define. O backend é simulado e guarda estado entre as requisições
 * (tests/e2e/support/workspace.js), então uma lista lida depois de uma alteração mostra essa
 * alteração.
 *
 * O que estes testes não provam é que o backend aplica as regras que a tela descreve (o limite do
 * plano, acima de tudo); isso é provado pelas suítes do próprio backend e, de ponta a ponta, por
 * tests/e2e/runtime/projects.spec.js.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  LUME,
  VERTICE,
  answerSession,
  problem,
  sessionExpired,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { simulateOverview } from '../support/overview.js';
import {
  ARCHIVE_ID,
  CAMPAIGN_ID,
  CREATED_ID,
  PORTAL_ID,
  projects,
  simulateWorkspace,
} from '../support/workspace.js';

const PROJECTS = `/projects?organization=${AURORA.id}`;

/**
 * Abre a página como a pessoa autenticada, com um papel na organização dos testes.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] o papel da pessoa autenticada
 * @param {object} [options.state] o estado do backend simulado
 * @returns {Promise<Awaited<ReturnType<typeof simulateWorkspace>>>} o backend simulado
 */
async function openAs(page, { role = 'OWNER', state = {} } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const workspace = await simulateWorkspace(page, AURORA.id, state);
  await page.goto(PROJECTS);
  await expect(page.getByRole('heading', { level: 1, name: 'Projetos' })).toBeVisible();
  // O título aparece antes da lista e do consumo: um cenário que conta requisições, ou lê o que
  // está na tela, começa quando a primeira leitura de cada um terminou.
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return workspace;
}

const projectList = (page) => page.getByRole('list', { name: 'Projetos', exact: true });
const usage = (page) => page.getByRole('region', { name: 'Uso do plano' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });
const createButton = (page) => page.getByRole('button', { name: 'Novo projeto' });

/** O item de um projeto. */
const entry = (page, name) => projectList(page).getByRole('listitem').filter({ hasText: name });

/** Os nomes dos projetos da lista na tela, em ordem. */
const namesIn = (page) => projectList(page).locator('.nx-project-list__name').allTextContents();

/** Projetos ativos bastantes para não sobrar vaga em um plano de cinco. */
function fiveActiveProjects() {
  const [portal, campaign, archived] = projects();
  const more = ['Site institucional', 'Aplicativo de campo', 'Relatórios mensais'].map(
    (name, index) => ({
      ...campaign,
      id: `d1000000-0000-4000-8000-0000000001${String(index).padStart(2, '0')}`,
      name,
    }),
  );
  return [portal, campaign, ...more, archived];
}

/** Sessenta projetos, duas páginas e um pouco da lista. */
const manyProjects = () =>
  Array.from({ length: 60 }, (_, index) => ({
    ...projects()[1],
    id: `d2000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
    name: `Projeto ${String(index + 1).padStart(2, '0')}`,
    status: index % 2 === 0 ? 'ACTIVE' : 'ARCHIVED',
  }));

/** Preenche o formulário de um projeto novo. */
async function fillCreation(page, { name, description = '' }) {
  await createButton(page).first().click();
  await dialog(page).getByLabel('Nome').fill(name);
  await dialog(page).getByLabel('Descrição (opcional)').fill(description);
}

const submitCreation = (page) =>
  dialog(page).getByRole('button', { name: 'Criar projeto' }).click();

test.describe('projects page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  // ----------------------------------------------------------------------------- o que um papel vê

  test('shows a proprietário every project, with its status, and the usage of the plan', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const workspace = await openAs(page);

    await expect(page).toHaveTitle(`Projetos · ${AURORA.name} · Nexus`);
    await expect(page.getByText('Todos os projetos desta organização')).toBeVisible();
    await expect(
      page.getByRole('heading', { level: 2, name: 'Projetos da organização' }),
    ).toBeVisible();
    await expect(projectList(page).getByRole('listitem')).toHaveCount(3);
    expect(await namesIn(page)).toEqual([
      'Portal do cliente',
      'Campanha de lançamento',
      'Migração do site antigo',
    ]);

    const portal = entry(page, 'Portal do cliente');
    await expect(portal).toContainText('Ativo');
    await expect(portal).toContainText('Área em que cada cliente acompanha as entregas.');
    await expect(portal).toContainText('Criado em 8 de jan. de 2027');
    await expect(portal.getByRole('link', { name: 'Portal do cliente' })).toHaveAttribute(
      'href',
      `/project?organization=${AURORA.id}&project=${PORTAL_ID}`,
    );
    await expect(entry(page, 'Migração do site antigo')).toContainText('Arquivado');
    await expect(entry(page, 'Migração do site antigo').getByRole('link')).toHaveAttribute(
      'href',
      `/project?organization=${AURORA.id}&project=${ARCHIVE_ID}`,
    );

    // Projetos arquivados são listados e não contam: dois ativos, dos cinco do plano.
    await expect(usage(page)).toContainText('Plano FREE');
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('2 de 5 projetos ativos');
    await expect(usage(page).getByRole('meter')).toHaveAttribute(
      'aria-valuetext',
      '2 de 5 projetos ativos',
    );
    await expect(usage(page)).toContainText('Restam 3 vagas para novos projetos.');
    await expect(createButton(page)).toBeVisible();

    // Uma leitura de cada parte, e nada mais da organização.
    expect(
      workspace.requests.map(({ method, resource }) => `${method} ${resource}`).sort(),
    ).toEqual(['GET /projects?limit=25', 'GET /usage']);
    console.expectClean();
  });

  test('marks the page in the navigation of the organization and leads to the other sections', async ({
    page,
  }) => {
    await openAs(page);
    await simulateOverview(page, AURORA);
    const nav = page.getByRole('navigation', { name: 'Seções da organização' });

    await expect(nav.getByRole('link')).toHaveText([
      'Visão geral',
      'Projetos',
      'Membros',
      'Plano',
      'Auditoria',
      'Configurações',
    ]);
    await expect(nav.getByRole('link', { name: 'Projetos' })).toHaveAttribute(
      'aria-current',
      'page',
    );
    await expect(nav.getByRole('link', { name: 'Visão geral' })).not.toHaveAttribute(
      'aria-current',
    );

    await nav.getByRole('link', { name: 'Visão geral' }).click();
    await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);
    await page
      .getByRole('navigation', { name: 'Seções da organização' })
      .getByRole('link', { name: 'Projetos' })
      .click();
    await expect(page).toHaveURL(PROJECTS);
  });

  test('opens the page of a project from its name', async ({ page }) => {
    await openAs(page);

    await entry(page, 'Portal do cliente').getByRole('link').click();

    await expect(page).toHaveURL(`/project?organization=${AURORA.id}&project=${PORTAL_ID}`);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Portal do cliente');
  });

  test('tells a gestor that the list is of the projects they participate in', async ({ page }) => {
    // Um gestor recebe só os próprios projetos; o consumo conta todos os da organização.
    await openAs(page, {
      role: 'MANAGER',
      state: { projects: [projects()[0]], otherActiveProjects: 2 },
    });

    await expect(
      page.getByText('Os projetos de que você participa nesta organização'),
    ).toBeVisible();
    await expect(page.getByRole('heading', { level: 2, name: 'Seus projetos' })).toBeVisible();
    expect(await namesIn(page)).toEqual(['Portal do cliente']);
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('3 de 5 projetos ativos');
    await expect(createButton(page)).toBeVisible();
  });

  for (const role of ['MEMBER', 'VIEWER']) {
    test(`offers no creation to the role ${role}, and keeps the sections it can read`, async ({
      page,
    }) => {
      const workspace = await openAs(page, { role, state: { projects: [projects()[0]] } });

      expect(await namesIn(page)).toEqual(['Portal do cliente']);
      await expect(createButton(page)).toHaveCount(0);
      await expect(usage(page).locator('.nx-usage__figure')).toHaveText('1 de 5 projetos ativos');
      await expect(
        page.getByRole('navigation', { name: 'Seções da organização' }).getByRole('link'),
      ).toHaveText(['Visão geral', 'Projetos', 'Plano']);
      expect(workspace.changes()).toEqual([]);
    });
  }

  test('says so when a person participates in no project, and offers nothing to who cannot create', async ({
    page,
  }) => {
    await openAs(page, { role: 'MEMBER', state: { projects: [] } });

    await expect(
      page.getByRole('heading', { name: 'Você ainda não participa de nenhum projeto' }),
    ).toBeVisible();
    await expect(page.getByText('quando quem conduz um deles adiciona você')).toBeVisible();
    await expect(createButton(page)).toHaveCount(0);
    await expectAccessible(page);
  });

  test('invites a proprietário to create the first project of the organization', async ({
    page,
  }) => {
    await openAs(page, { state: { projects: [] } });
    const empty = page.getByRole('region', { name: 'Projetos da organização' });

    await expect(empty.getByRole('heading', { name: 'Nenhum projeto ainda' })).toBeVisible();
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('0 de 5 projetos ativos');
    await expectAccessible(page);

    await empty.getByRole('button', { name: 'Novo projeto' }).click();
    await dialog(page).getByLabel('Nome').fill('Primeiro projeto');
    await submitCreation(page);

    // O botão que abriu o diálogo sumiu com o estado vazio: o foco fica na lista que tomou o seu
    // lugar.
    await expect(projectList(page).getByRole('listitem')).toHaveCount(1);
    await expect(projectList(page)).toBeFocused();
  });

  test('shows the suspension of the organization without asking for its projects', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, VERTICE.id);

    await page.goto(`/projects?organization=${VERTICE.id}`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
    expect(workspace.requests).toEqual([]);
    await expectAccessible(page);
  });

  for (const [what, address] of [
    [
      'an organization of somebody else',
      '/projects?organization=00000000-0000-4000-8000-000000000000',
    ],
    ['no organization', '/projects'],
    ['something that is no identifier', '/projects?organization=../../session'],
  ]) {
    test(`answers "not found" for an address that names ${what}, asking for nothing`, async ({
      page,
    }) => {
      await signedInWith(page);
      const asked = [];
      page.on('request', (request) => {
        const { pathname } = new URL(request.url());
        if (/\/organizations\/.+/.test(pathname)) {
          asked.push(pathname);
        }
      });

      await page.goto(address);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      expect(asked).toEqual([]);
    });
  }

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());
    const workspace = await simulateWorkspace(page, AURORA.id);

    await page.goto(PROJECTS);

    await expect(page).toHaveURL('/');
    expect(workspace.requests).toEqual([]);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto(PROJECTS);

    await expect(page).toHaveURL('/?session=expired');
  });

  // --------------------------------------------------------------------------------------- a lista

  test('pages through a list longer than one page, one request per page', async ({ page }) => {
    const workspace = await openAs(page, { state: { projects: manyProjects(), limit: 50 } });
    const paging = page.getByRole('navigation', { name: 'Páginas: Projetos' });

    await expect(projectList(page).getByRole('listitem')).toHaveCount(25);
    await expect(paging.getByRole('button', { name: 'Anterior' })).toBeDisabled();

    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(entry(page, 'Projeto 26')).toBeVisible();
    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(projectList(page).getByRole('listitem')).toHaveCount(10);
    await expect(paging.getByRole('button', { name: 'Próxima' })).toBeDisabled();

    await paging.getByRole('button', { name: 'Anterior' }).click();
    await expect(entry(page, 'Projeto 26')).toBeVisible();
    expect(
      workspace.requests
        .map(({ resource }) => resource)
        .filter((path) => path.startsWith('/projects')),
    ).toEqual([
      '/projects?limit=25',
      '/projects?limit=25&cursor=c25',
      '/projects?limit=25&cursor=c50',
      '/projects?limit=25&cursor=c25',
    ]);
    // O consumo não é lido de novo para virar uma página.
    expect(workspace.requests.filter(({ resource }) => resource === '/usage')).toHaveLength(1);
  });

  test('keeps the usage when the projects fail to load, and reads them when asked again', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', '/projects', problem(503, 'platform.dependency_unavailable'));

    await page.goto(PROJECTS);

    const list = page.getByRole('region', { name: 'Projetos da organização' });
    await expect(list.getByRole('alert')).toContainText('Código de suporte');
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('2 de 5 projetos ativos');
    await expectAccessible(page);

    await list.getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(projectList(page).getByRole('listitem')).toHaveCount(3);
  });

  test('keeps the projects when the usage fails to load, and reads it when asked again', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', '/usage', problem(503, 'platform.dependency_unavailable'));

    await page.goto(PROJECTS);

    await expect(usage(page).getByRole('alert')).toContainText('Código de suporte');
    await expect(usage(page).getByRole('meter')).toHaveCount(0);
    await expect(projectList(page).getByRole('listitem')).toHaveCount(3);
    await expectAccessible(page);

    const held = workspace.hold('GET', '/usage');
    await usage(page).getByRole('button', { name: 'Tentar novamente' }).click();
    // O botão sai junto com o erro: o foco fica no cartão, nunca no documento.
    await expect(usage(page).getByRole('status')).toBeAttached();
    await expect(usage(page).locator(':focus')).toHaveCount(1);
    held.release();
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('2 de 5 projetos ativos');
    await expect(usage(page).locator(':focus')).toHaveCount(1);
  });

  test('writes names and descriptions as text, whatever they contain', async ({ page }) => {
    const markup = '<img src=x onerror="window.nxInjected=1"><b>Portal</b>';
    const console = watchConsole(page);
    await openAs(page, {
      state: {
        projects: projects().map((project, index) =>
          index === 0 ? { ...project, name: markup, description: `${markup} descrito` } : project,
        ),
      },
    });

    await expect(entry(page, markup)).toContainText(`${markup} descrito`);
    await expect(page.locator('main img, main b')).toHaveCount(0);
    expect(await page.evaluate(() => window.nxInjected)).toBeUndefined();
    console.expectClean();
  });

  test('never makes an address out of an identifier that is not one', async ({ page }) => {
    await openAs(page, {
      state: {
        projects: projects().map((project, index) =>
          index === 0 ? { ...project, id: '../../members' } : project,
        ),
      },
    });

    await expect(entry(page, 'Portal do cliente')).toBeVisible();
    await expect(entry(page, 'Portal do cliente').getByRole('link')).toHaveCount(0);
    await expect(projectList(page).getByRole('link')).toHaveCount(2);
  });

  // ---------------------------------------------------------------------------- o consumo do plano

  test.describe('at the limit of the plan', () => {
    const atLimit = { projects: fiveActiveProjects() };

    test('tells a proprietário what frees a slot and that the PRO plan cannot be contracted yet', async ({
      page,
    }) => {
      await openAs(page, { state: atLimit });

      await expect(usage(page).locator('.nx-usage__figure')).toHaveText('5 de 5 projetos ativos');
      await expect(usage(page)).toContainText(
        'O limite de projetos ativos do plano foi atingido. Para criar outro, arquive um projeto que não esteja mais em uso: o arquivamento libera a vaga.',
      );
      await expect(usage(page)).toContainText(
        'O plano PRO permite até 50 projetos ativos. A contratação pelo Nexus ainda não está disponível.',
      );
      // Nada para clicar que contrate um plano: a única saída do cartão é a página que o explica.
      const links = usage(page).getByRole('link');
      await expect(links).toHaveText(['Ver plano e consumo']);
      await expect(links).toHaveAttribute('href', `/plan?organization=${AURORA.id}`);
      await expect(usage(page).getByRole('button')).toHaveCount(0);
      // A criação continua oferecida: quem decide é o backend, com os números daquele momento.
      await expect(createButton(page)).toBeEnabled();
      await expectAccessible(page);
    });

    for (const role of ['ADMIN', 'MANAGER']) {
      test(`tells the role ${role} what frees a slot, and nothing about contracting`, async ({
        page,
      }) => {
        await openAs(page, { role, state: atLimit });

        await expect(usage(page)).toContainText('arquive um projeto que não esteja mais em uso');
        await expect(usage(page)).not.toContainText(/\bPRO\b|[Cc]ontrat/);
      });
    }

    test('does not tell a leitor to archive, which the role cannot do', async ({ page }) => {
      await openAs(page, { role: 'VIEWER', state: atLimit });

      await expect(usage(page)).toContainText(
        'O limite de projetos ativos do plano foi atingido. Arquivar um projeto libera a vaga para um novo.',
      );
      await expect(usage(page)).not.toContainText('Para criar outro');
    });

    test('explains the refusal of a creation where it happens, and creates nothing', async ({
      page,
    }) => {
      const workspace = await openAs(page, { state: atLimit });

      await fillCreation(page, { name: 'Sexto projeto', description: 'Não cabe no plano.' });
      await submitCreation(page);

      const refusal = dialog(page).getByRole('alert');
      await expect(refusal).toContainText('O plano não tem vaga para outro projeto ativo');
      await expect(refusal).toContainText(
        'Nada foi criado. Arquive um projeto que não esteja mais em uso para liberar uma vaga. O plano PRO permite até 50 projetos ativos, e a contratação pelo Nexus ainda não está disponível.',
      );
      // O que foi digitado permanece, e o diálogo também.
      await expect(dialog(page).getByLabel('Nome')).toHaveValue('Sexto projeto');
      await expect(dialog(page).getByLabel('Descrição (opcional)')).toHaveValue(
        'Não cabe no plano.',
      );
      expect(workspace.projects).toHaveLength(6);
      expect(workspace.changes()).toHaveLength(1);
      await expectAccessible(page);

      // Fechar lê as duas partes de novo: o que está na tela pode ser o que levou à tentativa.
      const before = workspace.requests.length;
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect.poll(() => workspace.requests.length).toBe(before + 2);
      expect(workspace.changes()).toHaveLength(1);
    });

    test('tells a gestor what frees a slot and who contracts a bigger plan', async ({ page }) => {
      await openAs(page, { role: 'MANAGER', state: atLimit });

      await fillCreation(page, { name: 'Sexto projeto' });
      await submitCreation(page);

      const refusal = dialog(page).getByRole('alert');
      await expect(refusal).toContainText(
        'Nada foi criado. Arquive um projeto que não esteja mais em uso para liberar uma vaga. O plano PRO permite até 50 projetos ativos, e quem o contrata é quem tem o papel de Proprietário nesta organização.',
      );
    });

    test('creates when the numbers on screen were old and a slot had been freed', async ({
      page,
    }) => {
      const workspace = await openAs(page, { state: atLimit });
      // Alguém arquiva um projeto enquanto a página mostra o limite como atingido.
      workspace.changedElsewhere(CAMPAIGN_ID, { status: 'ARCHIVED' });

      await fillCreation(page, { name: 'Sexto projeto' });
      await submitCreation(page);

      await expect(toast(page, 'Projeto criado')).toBeVisible();
      await expect(usage(page).locator('.nx-usage__figure')).toHaveText('5 de 5 projetos ativos');
      await expect(entry(page, 'Campanha de lançamento')).toContainText('Arquivado');
    });
  });

  test('says that nothing was deleted when a plan ended with more projects than it allows', async ({
    page,
  }) => {
    await openAs(page, { state: { otherActiveProjects: 10 } });

    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('12 de 5 projetos ativos');
    await expect(usage(page)).toContainText(
      'Esta organização está acima do limite do plano: 12 projetos ativos para um limite de 5. Nada foi apagado, e os projetos existentes continuam funcionando.',
    );
    await expect(usage(page)).toContainText(
      'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite',
    );
    // A barra fica dentro da sua escala; os números dizem em quanto o limite foi passado.
    await expect(usage(page).getByRole('meter')).toHaveAttribute('value', '5');
    await expectAccessible(page);
  });

  test('shows the plan in force and its own limit for an organization on PRO', async ({ page }) => {
    await openAs(page, { state: { plan: 'PRO', limit: 50 } });

    await expect(usage(page)).toContainText('Plano PRO');
    await expect(usage(page).locator('.nx-usage__figure')).toHaveText('2 de 50 projetos ativos');
    await expect(usage(page)).toContainText('Restam 48 vagas para novos projetos.');
  });

  // ------------------------------------------------------------------------------ criar um projeto

  test.describe('creating a project', () => {
    test('creates once, shows the project first in the list and counts it in the usage', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page);

      await createButton(page).click();
      await expect(dialog(page).getByRole('heading', { name: 'Novo projeto' })).toBeVisible();
      await expect(dialog(page).getByLabel('Nome')).toBeFocused();
      await dialog(page).getByLabel('Nome').fill('  Aplicativo   de campo ');
      await dialog(page)
        .getByLabel('Descrição (opcional)')
        .fill('  Coleta de dados em visitas.\nSem conexão.  ');
      await submitCreation(page);

      await expect(toast(page, 'Projeto criado')).toContainText(
        'Aplicativo de campo já está na lista de projetos.',
      );
      await expect(page.locator('.modal')).toHaveCount(0);
      // A lista é lida de novo depois do aviso.
      await expect(entry(page, 'Aplicativo de campo')).toBeVisible();
      expect(await namesIn(page)).toEqual([
        'Aplicativo de campo',
        'Portal do cliente',
        'Campanha de lançamento',
        'Migração do site antigo',
      ]);
      await expect(entry(page, 'Aplicativo de campo').getByRole('link')).toHaveAttribute(
        'href',
        `/project?organization=${AURORA.id}&project=${CREATED_ID}`,
      );
      await expect(usage(page).locator('.nx-usage__figure')).toHaveText('3 de 5 projetos ativos');
      // O foco volta ao controle que abriu o diálogo.
      await expect(createButton(page)).toBeFocused();

      // Uma criação, como a API a guarda, com o token contra requisições forjadas.
      expect(workspace.changes()).toEqual([
        {
          method: 'POST',
          resource: '/projects',
          body: {
            name: 'Aplicativo de campo',
            description: 'Coleta de dados em visitas.\nSem conexão.',
          },
          csrf: CSRF_TOKEN,
          ifMatch: null,
        },
      ]);
      console.expectClean();
    });

    test('sends no description when the field is left blank', async ({ page }) => {
      const workspace = await openAs(page);

      await fillCreation(page, { name: 'Sem descrição', description: '   ' });
      await submitCreation(page);

      await expect(toast(page, 'Projeto criado')).toBeVisible();
      expect(workspace.changes()[0].body).toEqual({ name: 'Sem descrição' });
    });

    for (const [what, name] of [
      ['no name', ''],
      ['a name made of spaces', '    '],
    ]) {
      test(`asks for the name, and sends nothing, for ${what}`, async ({ page }) => {
        const workspace = await openAs(page);

        await fillCreation(page, { name });
        await submitCreation(page);

        const field = dialog(page).getByLabel('Nome');
        await expect(field).toHaveAttribute('aria-invalid', 'true');
        await expect(field).toHaveAccessibleDescription(/Informe o nome do projeto\./);
        await expect(field).toBeFocused();
        expect(workspace.changes()).toEqual([]);
      });
    }

    test('limits both fields to what the API accepts', async ({ page }) => {
      await openAs(page);
      await createButton(page).click();

      await expect(dialog(page).getByLabel('Nome')).toHaveAttribute('maxlength', '150');
      await expect(dialog(page).getByLabel('Descrição (opcional)')).toHaveAttribute(
        'maxlength',
        '2000',
      );
    });

    test('shows next to the field the name the API refused, keeping what was typed', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('POST', '/projects', problem(400, 'project.invalid_name'));

      await fillCreation(page, { name: 'Nome recusado', description: 'Fica como está.' });
      await submitCreation(page);

      const field = dialog(page).getByLabel('Nome');
      await expect(field).toHaveAttribute('aria-invalid', 'true');
      await expect(field).toHaveAccessibleDescription(
        /Use um nome de 1 a 150 caracteres, em uma só linha e sem caracteres de controle\./,
      );
      await expect(field).toHaveValue('Nome recusado');
      await expect(dialog(page).getByLabel('Descrição (opcional)')).toHaveValue('Fica como está.');
      expect(workspace.projects).toHaveLength(3);
    });

    test('says that the role no longer creates projects when the backend refuses', async ({
      page,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER', state: { projects: [] } });
      workspace.refuseNext('POST', '/projects', problem(403, 'authorization.permission_denied'));

      await fillCreation(page, { name: 'Projeto recusado' });
      await submitCreation(page);

      await expect(dialog(page).getByRole('alert')).toContainText(
        'Seu papel não permite criar projetos',
      );
      await expect(dialog(page).getByRole('alert')).toContainText('Nada foi criado.');
      expect(workspace.projects).toEqual([]);
    });

    test('reports a creation whose connection dropped as unknown, and never repeats it', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      let attempts = 0;
      await page.route(`**/organizations/${AURORA.id}/projects`, (route) => {
        if (route.request().method() !== 'POST') {
          return route.fallback();
        }
        attempts += 1;
        return route.abort('connectionreset');
      });

      await fillCreation(page, { name: 'Talvez criado' });
      await submitCreation(page);

      await expect(dialog(page).getByRole('alert')).toContainText(
        'O projeto ainda não aparece na lista',
      );
      await expect(dialog(page).getByLabel('Nome')).toHaveValue('Talvez criado');
      expect(attempts).toBe(1);

      // O projeto pode existir: fechar lê a lista, onde ele seria encontrado.
      const before = workspace.requests.length;
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect.poll(() => workspace.requests.length).toBe(before + 2);
      expect(attempts).toBe(1);
    });

    test('cannot be left while the creation is on its way, and then says what happened', async ({
      page,
      isMobile,
    }) => {
      const workspace = await openAs(page);
      const held = workspace.hold('POST', '/projects');

      await fillCreation(page, { name: 'Aplicativo de campo' });
      await submitCreation(page);

      await expect(dialog(page).getByRole('button', { name: 'Criar projeto' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Cancelar' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toBeHidden();
      await page.keyboard.press('Escape');
      if (!isMobile) {
        // Fora do diálogo, no fundo.
        await page.mouse.click(5, 5);
      }
      // O Bootstrap retira a classe `show` no instante em que um diálogo começa a fechar, então ela
      // ainda estar lá logo depois das tentativas é um veredito, e não questão de tempo.
      await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
      await expect.poll(() => workspace.changes()).toHaveLength(1);
      const before = workspace.requests.length;
      held.release();

      await expect(toast(page, 'Projeto criado')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(entry(page, 'Aplicativo de campo')).toBeVisible();
      expect(workspace.changes()).toHaveLength(1);
      expect(workspace.requests).toHaveLength(before + 2);
    });

    test('creates nothing and asks for nothing when the dialog is cancelled', async ({ page }) => {
      const workspace = await openAs(page);
      const before = workspace.requests.length;

      await fillCreation(page, { name: 'Desisti' });
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(createButton(page)).toBeFocused();
      expect(workspace.requests).toHaveLength(before);
    });

    test('says that the session ended, inside the dialog, and reads nothing again', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('POST', '/projects', sessionExpired());

      await fillCreation(page, { name: 'Aplicativo de campo' });
      await submitCreation(page);

      // Um aviso, da página, desenhado dentro do diálogo que está aberto; o formulário não
      // acrescenta outro.
      await expect(dialog(page)).toContainText('Sua sessão terminou');
      await expect(dialog(page).locator('form [role="alert"]')).toHaveCount(0);
      await expect(dialog(page).getByLabel('Nome')).toHaveValue('Aplicativo de campo');
      const before = workspace.requests.length;

      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.requests).toHaveLength(before);
    });

    test('shows the suspension when the organization is suspended while the dialog is open', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('POST', '/projects', problem(403, 'tenant.suspended'));

      await fillCreation(page, { name: 'Aplicativo de campo' });
      await submitCreation(page);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
      await expect(page).toHaveTitle('Projetos · Nexus');
      // Nada mais é pedido da organização.
      const before = workspace.requests.length;
      await expect(page.locator('main')).toBeFocused();
      expect(workspace.requests).toHaveLength(before);
    });

    test('sends the form with Enter and closes the dialog with Escape', async ({
      page,
      isMobile,
    }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      const workspace = await openAs(page);

      await createButton(page).focus();
      await page.keyboard.press('Enter');
      await expect(dialog(page).getByLabel('Nome')).toBeFocused();
      await page.keyboard.press('Escape');
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(createButton(page)).toBeFocused();
      expect(workspace.changes()).toEqual([]);

      await page.keyboard.press('Enter');
      // O campo recebe o foco quando o diálogo termina de abrir; a digitação espera por isso.
      await expect(dialog(page).getByLabel('Nome')).toBeFocused();
      await page.keyboard.type('Criado pelo teclado');
      await page.keyboard.press('Enter');

      await expect(toast(page, 'Projeto criado')).toBeVisible();
      await expect(entry(page, 'Criado pelo teclado')).toBeVisible();
      expect(workspace.changes()).toHaveLength(1);
    });

    test('keeps the keyboard inside the dialog', async ({ page, isMobile }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      await openAs(page);
      await createButton(page).click();
      await expect(dialog(page).getByLabel('Nome')).toBeFocused();

      // Duas voltas. Depois do último controle o foco sai do documento para a interface do próprio
      // navegador (o elemento ativo passa a ser o body) e volta para dentro do diálogo: o que nunca
      // pode acontecer é um controle da página atrás recebê-lo.
      const visited = [];
      for (let press = 0; press < 12; press += 1) {
        await page.keyboard.press('Tab');
        visited.push(
          await page.evaluate(() => {
            const active = document.activeElement;
            if (active === document.body) {
              return 'browser';
            }
            return active?.closest('.modal') ? 'dialog' : 'page behind';
          }),
        );
      }

      expect(visited).not.toContain('page behind');
      expect(visited.filter((stop) => stop === 'dialog').length).toBeGreaterThan(8);
    });

    test('has no automatically detectable accessibility problem in the dialog', async ({
      page,
    }) => {
      await openAs(page);
      await createButton(page).click();
      await expect(dialog(page).getByLabel('Nome')).toBeFocused();

      await expectAccessible(page);
    });
  });

  // ----------------------------------------------------- uma organização que deixa de ser mostrada

  test.describe('finding out from a read that the organization cannot be shown', () => {
    test('shows the suspension when the list finds it', async ({ page }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);
      workspace.refuseNext('GET', '/projects', problem(403, 'tenant.suspended'));

      await page.goto(PROJECTS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
      await expect(usage(page)).toHaveCount(0);
    });

    test('shows "not found" when only the usage finds that the person left the organization', async ({
      page,
    }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);
      workspace.refuseNext('GET', '/usage', problem(404, 'tenant.not_found'));

      await page.goto(PROJECTS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      await expect(projectList(page)).toHaveCount(0);
    });

    test('shows the suspension once when both reads are refused as the page opens', async ({
      page,
    }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);
      workspace.refuseNext('GET', '/projects', problem(403, 'tenant.suspended'));
      workspace.refuseNext('GET', '/usage', problem(403, 'tenant.suspended'));

      await page.goto(PROJECTS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.toast')).toHaveCount(0);
    });

    test('shows the suspension when the next page is refused', async ({ page }) => {
      const workspace = await openAs(page, { state: { projects: manyProjects(), limit: 50 } });
      workspace.refuseNext('GET', '/projects', problem(403, 'tenant.suspended'));

      await page
        .getByRole('navigation', { name: 'Páginas: Projetos' })
        .getByRole('button', { name: 'Próxima' })
        .click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('main')).toBeFocused();
    });
  });

  // --------------------------------------------------------------------- a página inteira, de novo

  test('asks only for the organization of the address, whatever is done on the page', async ({
    page,
  }) => {
    const asked = new Set();
    page.on('request', (request) => {
      const match = new URL(request.url()).pathname.match(/\/organizations\/([^/]+)/);
      if (match) {
        asked.add(match[1]);
      }
    });
    await openAs(page);

    await fillCreation(page, { name: 'Aplicativo de campo' });
    await submitCreation(page);
    await expect(toast(page, 'Projeto criado')).toBeVisible();

    expect([...asked]).toEqual([AURORA.id]);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await openAs(page);
    await expect(projectList(page).getByRole('listitem')).toHaveCount(3);
    await expect(usage(page).getByRole('meter')).toBeVisible();

    await expectAccessible(page);
  });

  test('never scrolls sideways, with a name and a description longer than the screen', async ({
    page,
  }) => {
    const long = 'Reestruturação-completa-do-atendimento-ao-cliente-corporativo-'.repeat(2);
    await openAs(page, {
      state: {
        projects: projects().map((project, index) =>
          index === 0 ? { ...project, name: long, description: `${long} ${long}` } : project,
        ),
      },
    });
    await expect(entry(page, long)).toBeVisible();

    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
  });
});
