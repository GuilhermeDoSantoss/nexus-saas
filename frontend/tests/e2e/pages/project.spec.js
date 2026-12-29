/**
 * One project of an organization (`/project?organization=<id>&project=<id>`): what each role is
 * offered, the edition with what happens when somebody else changed the project meanwhile, the
 * archiving, and the participants. The tasks of the project have their own file (tasks.spec.js).
 * The backend is simulated and keeps state between requests
 * (tests/e2e/support/workspace.js): a project carries a version, and a change made on a version
 * that is no longer the current one is refused with `412`, as the real one does.
 *
 * The rule these tests exist for: nothing a person typed is lost, and nothing somebody else did
 * is overwritten without the person having seen it. What they cannot prove is that the backend
 * refuses the stale version; that is proven by the backend's own suites and, end to end, by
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
import { ANA, BRUNO, CARLA, DAVI, UNNAMED } from '../support/people.js';
import {
  ARCHIVE_ID,
  CAMPAIGN_ID,
  PORTAL_ID,
  UNKNOWN_PROJECT_ID,
  participants,
  simulateWorkspace,
} from '../support/workspace.js';

const addressOf = (projectId) => `/project?organization=${AURORA.id}&project=${projectId}`;
const PORTAL = addressOf(PORTAL_ID);
const PORTAL_ROUTE = `/projects/${PORTAL_ID}`;

/**
 * Opens the page of a project as the signed-in person with a role in the organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] the role of the signed-in person
 * @param {string} [options.projectId] the project of the address
 * @param {object} [options.state] the state of the simulated backend
 * @returns {Promise<Awaited<ReturnType<typeof simulateWorkspace>>>} the simulated backend
 */
async function openAs(page, { role = 'OWNER', projectId = PORTAL_ID, state = {} } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const workspace = await simulateWorkspace(page, AURORA.id, state);
  await page.goto(addressOf(projectId));
  await expect(participantList(page).getByRole('listitem').first()).toBeVisible();
  return workspace;
}

const title = (page) => page.getByRole('heading', { level: 1 });
const facts = (page) => page.locator('.nx-project__facts');
const description = (page) => page.getByRole('region', { name: 'Descrição' });
const participantList = (page) => page.getByRole('list', { name: 'Participantes do projeto' });
const candidateList = (page) => page.getByRole('list', { name: 'Pessoas da organização' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, text) => page.locator('.toast').filter({ hasText: text });
const editButton = (page) => page.getByRole('button', { name: 'Editar' });
const archiveButton = (page) => page.getByRole('button', { name: 'Arquivar', exact: true });
const addButton = (page) => page.getByRole('button', { name: 'Adicionar participantes' });
const nameField = (page) => dialog(page).getByLabel('Nome');
const descriptionField = (page) => dialog(page).getByLabel('Descrição (opcional)');
const save = (page) => dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
const versionNotice = (page) => dialog(page).locator('.nx-version-notice');

/** The names of the people in a list on screen, in order. */
const namesIn = (list) => list.locator('.nx-people__name > span:first-child').allTextContents();

/** The entry of one person in a list. */
const entry = (list, name) => list.getByRole('listitem').filter({ hasText: name });

/** The changes the page asked for, as `METHOD resource`. */
const changesOf = (workspace) =>
  workspace.changes().map(({ method, resource }) => `${method} ${resource}`);

/**
 * The reads of the tasks and of the participants, in any order: what follows a read of the
 * project. The page opens on the board, one read for each column, where the columns fit, and on
 * the list elsewhere (tasks.spec.js). The filter of the tasks offers every participant, and the
 * list of participants shows a page of them.
 */
const readsOfTheParts = (isMobile) =>
  [
    ...(isMobile
      ? ['tasks?limit=25']
      : ['TODO', 'IN_PROGRESS', 'BLOCKED', 'DONE', 'CANCELED'].map(
          (status) => `tasks?status=${status}&limit=10`,
        )),
    'members?limit=100',
    'members?limit=25',
  ]
    .map((read) => `GET ${PORTAL_ROUTE}/${read}`)
    .sort();

/** Requests as `METHOD resource`, in alphabetical order. */
const sorted = (requests) => requests.map(({ method, resource }) => `${method} ${resource}`).sort();

/** The simulated project of the address. */
const portalOf = (workspace) => workspace.projects.find(({ id }) => id === PORTAL_ID);

test.describe('project page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  // ------------------------------------------------------------------------ what a role sees

  test('shows a proprietário the project, who participates in it, and every change', async ({
    page,
    isMobile,
  }) => {
    const console = watchConsole(page);
    const workspace = await openAs(page);

    await expect(page).toHaveTitle(`Portal do cliente · ${AURORA.name} · Nexus`);
    await expect(title(page)).toHaveText('Portal do cliente');
    await expect(facts(page)).toContainText('Ativo');
    await expect(facts(page)).toContainText('Criado em 8 de jan. de 2027');
    await expect(facts(page)).toContainText('Atualizado em 18 de jan. de 2027');
    // The line break of the description is kept.
    await expect(description(page).locator('.nx-project__description-text')).toHaveText(
      'Área em que cada cliente acompanha as entregas.\nPrimeira versão até o fim do trimestre.',
    );
    await expect(description(page).locator('.nx-project__description-text')).toHaveCSS(
      'white-space',
      'pre-line',
    );
    await expect(page.getByRole('link', { name: `Projetos de ${AURORA.name}` })).toHaveAttribute(
      'href',
      `/projects?organization=${AURORA.id}`,
    );

    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      'Carla Mendes',
      'Davi Rocha',
    ]);
    await expect(entry(participantList(page), 'Bruno Lima')).toContainText('Você');
    await expect(entry(participantList(page), 'Carla Mendes')).toContainText(
      'Participa desde 10 de jan. de 2027',
    );
    await expect(editButton(page)).toBeVisible();
    await expect(archiveButton(page)).toBeVisible();
    await expect(addButton(page)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Sair do projeto' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Remover Carla Mendes' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toBeHidden();
    await expect(page.getByRole('heading', { level: 2, name: 'Tarefas' })).toBeVisible();

    // The project first, then each of its parts and the names of the people: one read of each,
    // although the names are asked for by several parts at once.
    await expect.poll(() => workspace.requests.length).toBe(readsOfTheParts(isMobile).length + 2);
    expect(workspace.requests[0].resource).toBe(PORTAL_ROUTE);
    expect(sorted(workspace.requests.slice(1))).toEqual([
      'GET /collaborators?limit=100',
      ...readsOfTheParts(isMobile),
    ]);
    console.expectClean();
  });

  test('marks the projects section and leads back to the list', async ({ page }) => {
    await openAs(page);
    const nav = page.getByRole('navigation', { name: 'Seções da organização' });

    await expect(nav.getByRole('link', { name: 'Projetos' })).toHaveAttribute(
      'aria-current',
      'page',
    );

    await page.getByRole('link', { name: `Projetos de ${AURORA.name}` }).click();
    await expect(page).toHaveURL(`/projects?organization=${AURORA.id}`);
    await expect(page.getByRole('heading', { level: 1, name: 'Projetos' })).toBeVisible();
  });

  test('offers a gestor the same changes to a project they participate in', async ({ page }) => {
    await openAs(page, { role: 'MANAGER' });

    await expect(editButton(page)).toBeVisible();
    await expect(archiveButton(page)).toBeVisible();
    await expect(addButton(page)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Remover Davi Rocha' })).toBeVisible();
  });

  test('shows a membro the project and its participants, and offers no change', async ({
    page,
  }) => {
    const workspace = await openAs(page, { role: 'MEMBER' });

    await expect(title(page)).toHaveText('Portal do cliente');
    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      'Carla Mendes',
      'Davi Rocha',
    ]);
    await expect(editButton(page)).toHaveCount(0);
    await expect(archiveButton(page)).toHaveCount(0);
    await expect(addButton(page)).toHaveCount(0);
    await expect(participantList(page).getByRole('button')).toHaveCount(0);
    expect(workspace.changes()).toEqual([]);
    await expectAccessible(page);
  });

  test('shows a leitor the participants without the names the role is not answered, and says why', async ({
    page,
  }) => {
    const workspace = await openAs(page, { role: 'VIEWER' });

    // The person's own name comes from the session; the others are told apart by the identifier.
    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      `Pessoa (final ${CARLA.identityId.slice(-4)})`,
      `Pessoa (final ${DAVI.identityId.slice(-4)})`,
    ]);
    // Visible, not only in the document: the line is hidden when there is nothing to explain.
    await expect(
      page.getByText(
        'Com o papel de leitor, você vê cada participante pelo final do identificador',
      ),
    ).toBeVisible();
    await expect(editButton(page)).toHaveCount(0);
    await expect(addButton(page)).toHaveCount(0);
    // The list of collaborators would be refused to this role, so it is never asked for.
    expect(workspace.requests.map(({ resource }) => resource)).not.toContainEqual(
      expect.stringContaining('/collaborators'),
    );
    await expectAccessible(page);
  });

  test('shows an archived project as read-only, to a proprietário too', async ({ page }) => {
    const workspace = await openAs(page, { projectId: ARCHIVE_ID });

    await expect(title(page)).toHaveText('Migração do site antigo');
    await expect(facts(page)).toContainText('Arquivado');
    await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toContainText(
      'Este projeto fica só para consulta: nada nele pode ser alterado, e ele não conta no limite de projetos ativos do plano.',
    );
    await expect(editButton(page)).toBeHidden();
    await expect(archiveButton(page)).toBeHidden();
    await expect(addButton(page)).toBeHidden();
    // A person who never signed in with a name is told apart by the end of the identifier.
    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      `Pessoa (final ${UNNAMED.identityId.slice(-4)})`,
    ]);
    await expect(participantList(page).getByRole('button')).toHaveCount(0);
    expect(workspace.changes()).toEqual([]);
    await expectAccessible(page);
  });

  test('says that a project has no description, and that it has no participants', async ({
    page,
  }) => {
    await signedInWith(page);
    await simulateWorkspace(page, AURORA.id, {
      participants: { ...participants(), [CAMPAIGN_ID]: [] },
    });

    await page.goto(addressOf(CAMPAIGN_ID));

    await expect(title(page)).toHaveText('Campanha de lançamento');
    await expect(description(page)).toContainText('Este projeto não tem descrição.');
    // Created and never changed: only one date is worth showing.
    await expect(facts(page)).not.toContainText('Atualizado em');
    const people = page.getByRole('region', { name: 'Participantes' });
    await expect(people.getByRole('heading', { name: 'Nenhum participante' })).toBeVisible();
    await expect(people).toContainText(
      'Adicione as pessoas da organização que vão trabalhar neste projeto.',
    );
    await expectAccessible(page);
  });

  test('shows the participants by identifier, and says so, when the names cannot be read', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', '/collaborators', problem(503, 'platform.dependency_unavailable'));

    await page.goto(PORTAL);

    await expect(participantList(page).getByRole('listitem')).toHaveCount(3);
    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      `Pessoa (final ${CARLA.identityId.slice(-4)})`,
      `Pessoa (final ${DAVI.identityId.slice(-4)})`,
    ]);
    await expect(
      page
        .getByRole('region', { name: 'Participantes' })
        .getByText('Os nomes não puderam ser carregados agora'),
    ).toBeVisible();
    // The removal is still offered, named by what the list shows.
    await expect(
      page.getByRole('button', { name: `Remover Pessoa (final ${CARLA.identityId.slice(-4)})` }),
    ).toBeVisible();
  });

  // ------------------------------------------------------------- what the address may name

  test('answers "project not found" for a project this person is not answered', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);

    await page.goto(addressOf(UNKNOWN_PROJECT_ID));

    await expect(title(page)).toHaveText('Não encontramos este projeto');
    await expect(page.locator('main')).toContainText(
      'o projeto pode não existir ou você pode não participar dele',
    );
    await expect(page.getByRole('link', { name: 'Ver os projetos' })).toHaveAttribute(
      'href',
      `/projects?organization=${AURORA.id}`,
    );
    // The organization is still there: its sections stay, and the title still names it.
    await expect(
      page.getByRole('navigation', { name: 'Seções da organização' }).getByRole('link'),
    ).toHaveText(['Visão geral', 'Projetos', 'Membros', 'Plano', 'Auditoria', 'Configurações']);
    await expect(page).toHaveTitle(`Projeto · ${AURORA.name} · Nexus`);
    // The project was asked for once, and nothing that belongs to it.
    expect(workspace.requests.map(({ resource }) => resource)).toEqual([
      `/projects/${UNKNOWN_PROJECT_ID}`,
    ]);
    await expectAccessible(page);
  });

  for (const [what, query] of [
    ['no project', ''],
    ['something that is no identifier', '&project=..%2F..%2Fusage'],
    ['two projects', `&project=${PORTAL_ID}&project=${CAMPAIGN_ID}`],
  ]) {
    test(`answers "project not found" for an address with ${what}, asking for nothing`, async ({
      page,
    }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);

      await page.goto(`/project?organization=${AURORA.id}${query}`);

      await expect(title(page)).toHaveText('Não encontramos este projeto');
      expect(workspace.requests).toEqual([]);
    });
  }

  test('shows the suspension of the organization without asking for the project', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, VERTICE.id);

    await page.goto(`/project?organization=${VERTICE.id}&project=${PORTAL_ID}`);

    await expect(title(page)).toHaveText(`${VERTICE.name} está suspensa`);
    await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
    expect(workspace.requests).toEqual([]);
  });

  test('answers "organization not found" for an organization of somebody else', async ({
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

    await page.goto(
      `/project?organization=00000000-0000-4000-8000-000000000000&project=${PORTAL_ID}`,
    );

    await expect(title(page)).toHaveText('Não encontramos esta organização');
    expect(asked).toEqual([]);
  });

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());
    const workspace = await simulateWorkspace(page, AURORA.id);

    await page.goto(PORTAL);

    await expect(page).toHaveURL('/');
    expect(workspace.requests).toEqual([]);
  });

  test('shows a failure to read the project, with a way to try again and a way out', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', PORTAL_ROUTE, problem(503, 'platform.dependency_unavailable'));

    await page.goto(PORTAL);

    await expect(page.getByRole('alert')).toContainText('Código de suporte');
    await expect(title(page)).toBeVisible();
    await expect(page.getByRole('link', { name: 'Ver os projetos' })).toBeVisible();
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(title(page)).toHaveText('Portal do cliente');
  });

  test('writes the name and the description as text, whatever they contain', async ({ page }) => {
    const markup = '<img src=x onerror="window.nxInjected=1"><b>Portal</b>';
    const console = watchConsole(page);
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    Object.assign(portalOf(workspace), { name: markup, description: `${markup} descrito` });

    await page.goto(PORTAL);

    await expect(title(page)).toHaveText(markup);
    await expect(description(page)).toContainText(`${markup} descrito`);
    await expect(page).toHaveTitle(`${markup} · ${AURORA.name} · Nexus`);
    // The name also reaches the titles of the dialogs.
    await archiveButton(page).click();
    await expect(dialog(page)).toHaveAccessibleName(`Arquivar o projeto ${markup}?`);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await addButton(page).click();
    await expect(dialog(page)).toHaveAccessibleName(`Adicionar participantes a ${markup}`);

    await expect(page.locator('main img, .modal img, main b, .modal b')).toHaveCount(0);
    expect(await page.evaluate(() => window.nxInjected)).toBeUndefined();
    console.expectClean();
  });

  // ------------------------------------------------------------------------------- editing

  test.describe('editing the project', () => {
    test('sends only what changed, on the version on screen, and shows the result', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page);
      const version = workspace.tagOf(PORTAL_ID);

      await editButton(page).click();
      await expect(dialog(page).getByRole('heading', { name: 'Editar projeto' })).toBeVisible();
      await expect(nameField(page)).toBeFocused();
      await expect(nameField(page)).toHaveValue('Portal do cliente');
      await expect(descriptionField(page)).toHaveValue(
        'Área em que cada cliente acompanha as entregas.\nPrimeira versão até o fim do trimestre.',
      );
      await expect(versionNotice(page)).toBeHidden();
      await nameField(page).fill('  Portal   de clientes ');
      await save(page);

      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(title(page)).toHaveText('Portal de clientes');
      await expect(page).toHaveTitle(`Portal de clientes · ${AURORA.name} · Nexus`);
      await expect(facts(page)).toContainText('Atualizado em 20 de jan. de 2027');
      await expect(editButton(page)).toBeFocused();

      // The description was not touched, so it is not sent: it cannot overwrite anything.
      expect(workspace.changes()).toEqual([
        {
          method: 'PATCH',
          resource: PORTAL_ROUTE,
          body: { name: 'Portal de clientes' },
          csrf: CSRF_TOKEN,
          ifMatch: version,
        },
      ]);
      console.expectClean();
    });

    test('removes the description when the field is emptied', async ({ page }) => {
      const workspace = await openAs(page);

      await editButton(page).click();
      await descriptionField(page).fill('   ');
      await save(page);

      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(description(page)).toContainText('Este projeto não tem descrição.');
      expect(workspace.changes()[0].body).toEqual({ description: null });
    });

    test('uses the new version for a second edition, without reading the project again', async ({
      page,
    }) => {
      const workspace = await openAs(page);

      await editButton(page).click();
      await nameField(page).fill('Portal de clientes');
      await save(page);
      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      const version = workspace.tagOf(PORTAL_ID);
      await editButton(page).click();
      await nameField(page).fill('Portal dos clientes');
      await save(page);

      await expect(title(page)).toHaveText('Portal dos clientes');
      expect(workspace.changes().map(({ ifMatch }) => ifMatch)).toEqual(['"3.e2e"', version]);
      expect(version).toBe('"4.e2e"');
    });

    for (const [what, change] of [
      ['nothing was changed', async () => {}],
      [
        'only the spaces around the name changed',
        async (page) => nameField(page).fill('  Portal do cliente  '),
      ],
    ]) {
      test(`says so and sends nothing when ${what}`, async ({ page }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await change(page);
        await save(page);

        await expect(dialog(page).getByRole('alert')).toContainText(
          'Nada foi alterado. Mude o nome ou a descrição, ou cancele.',
        );
        expect(workspace.changes()).toEqual([]);
      });
    }

    test('asks for a name when it is emptied, and sends nothing', async ({ page }) => {
      const workspace = await openAs(page);

      await editButton(page).click();
      await nameField(page).fill('   ');
      await save(page);

      await expect(nameField(page)).toHaveAttribute('aria-invalid', 'true');
      await expect(nameField(page)).toHaveAccessibleDescription(/Informe o nome do projeto\./);
      expect(workspace.changes()).toEqual([]);
    });

    test('changes nothing and asks for nothing when the dialog is cancelled', async ({ page }) => {
      const workspace = await openAs(page);
      const before = workspace.requests.length;

      await editButton(page).click();
      await nameField(page).fill('Descartado');
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(title(page)).toHaveText('Portal do cliente');
      await expect(editButton(page)).toBeFocused();
      expect(workspace.requests).toHaveLength(before);
    });

    test('cannot be left while the change is on its way', async ({ page, isMobile }) => {
      const workspace = await openAs(page);
      const held = workspace.hold('PATCH', PORTAL_ROUTE);

      await editButton(page).click();
      await nameField(page).fill('Portal de clientes');
      await save(page);

      await expect(dialog(page).getByRole('button', { name: 'Salvar alterações' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Cancelar' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toBeHidden();
      await page.keyboard.press('Escape');
      if (!isMobile) {
        // Outside the dialog, on the backdrop.
        await page.mouse.click(5, 5);
      }
      await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
      held.release();

      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.changes()).toHaveLength(1);
    });

    // ------------------------------------- somebody else changed the project in the meantime

    test.describe('when somebody else changed the project meanwhile', () => {
      test('keeps what was typed, shows the current value next to it, and saves only when asked again', async ({
        page,
      }) => {
        const console = watchConsole(page);
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        // Somebody renames the project while the form is open.
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
        await save(page);

        // The change was refused, and the person is told it is not saved.
        const refusal = dialog(page).getByRole('alert');
        await expect(refusal).toContainText('O projeto mudou enquanto você editava');
        await expect(refusal).toContainText('Suas alterações ainda não foram salvas.');
        await expect(versionNotice(page)).toBeVisible();
        // What was typed stays; the current value is shown next to it, not over it.
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(versionNotice(page)).toContainText(
          'Outra pessoa alterou o mesmo que você. O que você escreveu continua nos campos, e a versão atual é esta:',
        );
        await expect(versionNotice(page).locator('dt')).toHaveText(['Nome atual']);
        await expect(versionNotice(page).locator('dd')).toHaveText(['Portal de clientes']);
        await expect(versionNotice(page)).toContainText(
          'Salvar de novo substitui a versão atual pelo que você escreveu.',
        );
        // Every sentence of the notice, and nothing else: an exact list also catches what a
        // search for one sentence does not, such as a value that is not text written as one.
        await expect
          .poll(() =>
            versionNotice(page).evaluate((notice) =>
              Array.from(notice.childNodes, (node) =>
                node.nodeType === Node.TEXT_NODE ? node.data : node.localName,
              ),
            ),
          )
          .toEqual(['p', 'dl', 'p', 'button']);
        // The page behind the dialog shows the current version as well.
        await expect(title(page)).toHaveText('Portal de clientes');
        // Nothing was overwritten, and nothing was sent again by the page on its own.
        expect(portalOf(workspace).name).toBe('Portal de clientes');
        expect(changesOf(workspace)).toEqual([`PATCH ${PORTAL_ROUTE}`]);
        await expectAccessible(page);

        // Only a second save, made after seeing the other value, replaces it.
        const current = workspace.tagOf(PORTAL_ID);
        await save(page);

        await expect(toast(page, 'Projeto atualizado')).toBeVisible();
        await expect(title(page)).toHaveText('Portal 2.0');
        expect(workspace.changes().map(({ body, ifMatch }) => ({ body, ifMatch }))).toEqual([
          { body: { name: 'Portal 2.0' }, ifMatch: '"3.e2e"' },
          { body: { name: 'Portal 2.0' }, ifMatch: current },
        ]);
        expect(console.problems).toEqual([expect.stringContaining('412 (Precondition Failed)')]);
      });

      test('brings up to date the fields that were not touched, and never sends them back', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        // Somebody rewrites the description, which this person did not touch.
        workspace.changedElsewhere(PORTAL_ID, {
          description: 'Entregas e prazos de cada cliente.',
        });
        await save(page);

        await expect(versionNotice(page)).toContainText(
          'Outra pessoa alterou este projeto. Os campos em que você não tinha mexido agora mostram a versão atual: confira e salve de novo.',
        );
        await expect(versionNotice(page).locator('dl')).toHaveCount(0);
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(descriptionField(page)).toHaveValue('Entregas e prazos de cada cliente.');
        await expect(description(page)).toContainText('Entregas e prazos de cada cliente.');

        await save(page);

        await expect(toast(page, 'Projeto atualizado')).toBeVisible();
        // The other person's description survived: it was never part of what this person sent.
        expect(portalOf(workspace)).toMatchObject({
          name: 'Portal 2.0',
          description: 'Entregas e prazos de cada cliente.',
        });
        expect(workspace.changes().map(({ body }) => body)).toEqual([
          { name: 'Portal 2.0' },
          { name: 'Portal 2.0' },
        ]);
      });

      test('says which fields were brought up to date when another one is in conflict', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes', description: null });
        await save(page);

        await expect(versionNotice(page).locator('dt')).toHaveText(['Nome atual']);
        await expect(versionNotice(page)).toContainText(
          'Os campos em que você não tinha mexido agora mostram a versão atual.',
        );
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(descriptionField(page)).toHaveValue('');
      });

      test('shows a description that was removed as the current value of a conflict', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await descriptionField(page).fill('Minha versão da descrição.');
        workspace.changedElsewhere(PORTAL_ID, { description: null });
        await save(page);

        await expect(versionNotice(page).locator('dt')).toHaveText(['Descrição atual']);
        await expect(versionNotice(page).locator('dd')).toHaveText(['Sem descrição']);
        await expect(descriptionField(page)).toHaveValue('Minha versão da descrição.');
      });

      test('lets the person give up their text for the current version, and then has nothing to save', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
        await save(page);
        await versionNotice(page).getByRole('button', { name: 'Usar a versão atual' }).click();

        await expect(nameField(page)).toHaveValue('Portal de clientes');
        await expect(nameField(page)).toBeFocused();
        await expect(versionNotice(page)).toHaveText(
          'Os campos agora mostram a versão atual. O que você tinha escrito foi descartado.',
        );

        await save(page);
        await expect(dialog(page).getByRole('alert')).toContainText('Nada foi alterado.');
        expect(portalOf(workspace).name).toBe('Portal de clientes');
        expect(changesOf(workspace)).toEqual([`PATCH ${PORTAL_ROUTE}`]);
      });

      test('does not take for an edition a blank that the API keeps and the form does not', async ({
        page,
      }) => {
        // A non-breaking space at the end, as a paste from a document leaves: the API stores it,
        // and trimming in the browser removes it.
        const workspace = await openAs(page);
        portalOf(workspace).description = 'Primeira versão.\u00A0';
        await page.reload();
        await expect(participantList(page).getByRole('listitem').first()).toBeVisible();

        await editButton(page).click();
        await save(page);
        await expect(dialog(page).getByRole('alert')).toContainText('Nada foi alterado.');
        expect(workspace.changes()).toEqual([]);

        await nameField(page).fill('Portal 2.0');
        workspace.changedElsewhere(PORTAL_ID, { description: 'Reescrita por outra pessoa.' });
        await save(page);

        // Not a conflict: this person never touched the description.
        await expect(versionNotice(page).locator('dl')).toHaveCount(0);
        await expect(descriptionField(page)).toHaveValue('Reescrita por outra pessoa.');
        await save(page);
        await expect(toast(page, 'Projeto atualizado')).toBeVisible();
        expect(workspace.changes().map(({ body }) => body)).toEqual([
          { name: 'Portal 2.0' },
          { name: 'Portal 2.0' },
        ]);
      });

      test('says there is nothing to save when the other person wrote the same', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal de clientes');
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
        await save(page);

        await expect(versionNotice(page)).toHaveText(
          'A versão atual já tem exatamente o que você escreveu. Não há nada a salvar: feche esta janela.',
        );
        await expect(title(page)).toHaveText('Portal de clientes');
      });

      test('says that only something else changed when the edited fields are as they were', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        // The version moved without a change to the name or the description: the other person
        // wrote a description and took it back.
        workspace.changedElsewhere(PORTAL_ID, {});
        await save(page);

        await expect(versionNotice(page)).toHaveText(
          'Outra pessoa alterou este projeto, sem mudar o que você editou. Confira e salve de novo.',
        );
        await save(page);
        await expect(title(page)).toHaveText('Portal 2.0');
        expect(workspace.changes()).toHaveLength(2);
      });

      test('keeps what was typed when the current version cannot be read, and tries again on the next save', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
        workspace.refuseNext('GET', PORTAL_ROUTE, problem(503, 'platform.dependency_unavailable'));
        await save(page);

        await expect(dialog(page).getByRole('alert')).toContainText('Código de suporte');
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(versionNotice(page)).toBeHidden();
        expect(portalOf(workspace).name).toBe('Portal de clientes');

        // The next save meets the same refusal, and this time the current version is read.
        await save(page);
        await expect(versionNotice(page).locator('dd')).toHaveText(['Portal de clientes']);
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        expect(portalOf(workspace).name).toBe('Portal de clientes');
      });

      test('says that nothing can be saved when the version in force is of an archived project', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        // Archived between the refusal of the version and the read of the one in force.
        workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(412, 'project.version_mismatch'));
        workspace.changedElsewhere(PORTAL_ID, {
          name: 'Portal de clientes',
          status: 'ARCHIVED',
        });
        await save(page);

        await expect(versionNotice(page)).toHaveText(
          'O projeto foi arquivado por outra pessoa e não pode mais ser alterado. O que você escreveu continua nos campos, para copiar se precisar.',
        );
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(facts(page)).toContainText('Arquivado');
        expect(workspace.changes()).toHaveLength(1);
      });

      test('says that the project was archived, keeps the text, and shows the page as read-only', async ({
        page,
      }) => {
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
        await save(page);

        const refusal = dialog(page).getByRole('alert');
        await expect(refusal).toContainText('Este projeto está arquivado');
        await expect(refusal).toContainText('Nada foi alterado.');
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        // The page behind already says so.
        await expect(facts(page)).toContainText('Arquivado');
        expect(portalOf(workspace).name).toBe('Portal do cliente');

        // The control that opened the dialog is gone with the changes: the focus rests on the
        // main region instead of falling to the document.
        await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
        await expect(page.locator('.modal')).toHaveCount(0);
        await expect(editButton(page)).toBeHidden();
        await expect(page.locator('main')).toBeFocused();
        await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toBeVisible();
      });
    });

    test('shows next to the field the name the API refused', async ({ page }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(400, 'project.invalid_name'));

      await editButton(page).click();
      await nameField(page).fill('Nome recusado');
      await save(page);

      await expect(nameField(page)).toHaveAttribute('aria-invalid', 'true');
      await expect(nameField(page)).toHaveAccessibleDescription(
        /Use um nome de 1 a 150 caracteres, em uma só linha e sem caracteres de controle\./,
      );
      await expect(nameField(page)).toHaveValue('Nome recusado');
    });

    test('says that the role no longer allows the change, and reads the page again on closing', async ({
      page,
      isMobile,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });
      workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(403, 'authorization.permission_denied'));

      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      await expect(dialog(page).getByRole('alert')).toContainText(
        'Seu papel não permite esta alteração',
      );
      const before = workspace.requests.length;
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      // The project and, after it, its parts.
      const parts = readsOfTheParts(isMobile);
      await expect.poll(() => workspace.requests.length).toBe(before + 1 + parts.length);
      const [project, ...others] = workspace.requests.slice(before);
      expect(project.resource).toBe(PORTAL_ROUTE);
      expect(sorted(others)).toEqual(parts);
    });

    test('shows "project not found" when the project is no longer answered to the person', async ({
      page,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });
      workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(404, 'project.not_found'));

      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      await expect(title(page)).toHaveText('Não encontramos este projeto');
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeVisible();
      const before = workspace.requests.length;
      await expect(page.locator('main')).toBeFocused();
      expect(workspace.requests).toHaveLength(before);
    });

    test('shows the suspension when the organization is suspended while the dialog is open', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(403, 'tenant.suspended'));

      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      await expect(title(page)).toHaveText(`${AURORA.name} está suspensa`);
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
    });

    test('says that the session ended, inside the dialog, and keeps what was typed', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('PATCH', PORTAL_ROUTE, sessionExpired());

      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      await expect(dialog(page)).toContainText('Sua sessão terminou');
      await expect(dialog(page).locator('form [role="alert"]')).toHaveCount(0);
      await expect(nameField(page)).toHaveValue('Portal 2.0');
      const before = workspace.requests.length;
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.requests).toHaveLength(before);
    });
  });

  // ------------------------------------------------------------------------------ archiving

  test.describe('archiving the project', () => {
    const confirm = (page) =>
      dialog(page).getByRole('button', { name: 'Arquivar projeto' }).click();

    test('asks first, saying that it cannot be undone, and archives once', async ({ page }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page);
      const version = workspace.tagOf(PORTAL_ID);

      await archiveButton(page).click();

      const question = dialog(page);
      await expect(question).toHaveAccessibleName('Arquivar o projeto Portal do cliente?');
      await expect(question).toContainText('O projeto passa a ser só para consulta');
      await expect(question).toContainText(
        'Ele deixa de contar no limite de projetos ativos do plano.',
      );
      await expect(question).toContainText('O arquivamento não pode ser desfeito.');
      // The safe answer has the focus.
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expectAccessible(page);
      expect(workspace.changes()).toEqual([]);

      await confirm(page);

      await expect(toast(page, 'Projeto arquivado')).toContainText(
        'Portal do cliente agora fica só para consulta.',
      );
      await expect(facts(page)).toContainText('Arquivado');
      await expect(page.getByRole('region', { name: 'Projeto arquivado' })).toBeVisible();
      await expect(editButton(page)).toBeHidden();
      await expect(archiveButton(page)).toBeHidden();
      await expect(addButton(page)).toBeHidden();
      await expect(participantList(page).getByRole('listitem')).toHaveCount(3);
      await expect(participantList(page).getByRole('button')).toHaveCount(0);
      // The control that was used is gone: the focus rests on the main region.
      await expect(page.locator('main')).toBeFocused();
      expect(workspace.changes()).toEqual([
        {
          method: 'DELETE',
          resource: PORTAL_ROUTE,
          body: null,
          csrf: CSRF_TOKEN,
          ifMatch: version,
        },
      ]);
      console.expectClean();
      await expectAccessible(page);
    });

    test('archives nothing when the question is answered with no', async ({ page }) => {
      const workspace = await openAs(page);

      await archiveButton(page).click();
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(archiveButton(page)).toBeFocused();
      await expect(facts(page)).toContainText('Ativo');
      expect(workspace.changes()).toEqual([]);
    });

    test('leaves the focus on the page when the button that asked is gone', async ({ page }) => {
      const workspace = await openAs(page);
      // A read of the project is on its way while the question is on screen, and brings the
      // news that somebody archived it: the button that opened the question is hidden.
      const held = workspace.hold('GET', PORTAL_ROUTE);
      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      await archiveButton(page).click();
      await expect(dialog(page).getByRole('button', { name: 'Cancelar' })).toBeFocused();
      workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
      held.release();
      await expect(facts(page)).toContainText('Arquivado');

      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.locator('main')).toBeFocused();
    });

    test('keeps the button busy, unable to start another archiving, until the answer', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      const held = workspace.hold('DELETE', PORTAL_ROUTE);

      await archiveButton(page).click();
      await confirm(page);

      await expect(archiveButton(page)).toBeDisabled();
      await expect(archiveButton(page)).toHaveAttribute('aria-busy', 'true');
      held.release();

      await expect(toast(page, 'Projeto arquivado')).toBeVisible();
      expect(workspace.changes()).toHaveLength(1);
    });

    test('does not archive a project somebody changed meanwhile: shows it and lets the person decide again', async ({
      page,
    }) => {
      const workspace = await openAs(page);

      await archiveButton(page).click();
      // Somebody renames the project while the question is on screen.
      workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
      await confirm(page);

      await expect(toast(page, 'O projeto mudou antes do arquivamento')).toContainText(
        'Outra pessoa alterou este projeto, e ele não foi arquivado. Confira a versão atual e arquive de novo se ainda fizer sentido.',
      );
      await expect(title(page)).toHaveText('Portal de clientes');
      await expect(facts(page)).toContainText('Ativo');
      expect(portalOf(workspace).status).toBe('ACTIVE');
      // Asked once, never repeated by the page.
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}`]);
      await expect(archiveButton(page)).toBeEnabled();

      // The second decision is made on the version now on screen.
      const current = workspace.tagOf(PORTAL_ID);
      await archiveButton(page).click();
      await expect(dialog(page)).toHaveAccessibleName('Arquivar o projeto Portal de clientes?');
      await confirm(page);

      await expect(toast(page, 'Projeto arquivado')).toBeVisible();
      expect(workspace.changes().map(({ ifMatch }) => ifMatch)).toEqual(['"3.e2e"', current]);
      expect(portalOf(workspace).status).toBe('ARCHIVED');
    });

    test('says that the project was already archived when that is what somebody else did', async ({
      page,
    }) => {
      const workspace = await openAs(page);

      await archiveButton(page).click();
      workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
      await confirm(page);

      await expect(toast(page, 'O projeto já estava arquivado')).toContainText(
        'Outra pessoa arquivou este projeto antes de você.',
      );
      await expect(page.locator('.nx-toast--danger')).toHaveCount(0);
      await expect(facts(page)).toContainText('Arquivado');
      await expect(archiveButton(page)).toBeHidden();
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}`]);
    });

    test('says that the role no longer allows it, and reads the page again', async ({
      page,
      isMobile,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });
      const parts = readsOfTheParts(isMobile);
      // The project, its parts and the names: everything the opening asks for has arrived.
      await expect.poll(() => workspace.requests.length).toBe(parts.length + 2);
      workspace.refuseNext('DELETE', PORTAL_ROUTE, problem(403, 'authorization.permission_denied'));
      const before = workspace.requests.length;

      await archiveButton(page).click();
      await confirm(page);

      await expect(toast(page, 'Seu papel não permite esta alteração')).toContainText(
        'Nada foi alterado.',
      );
      await expect(facts(page)).toContainText('Ativo');
      // The refused change, then the project and its parts again.
      await expect.poll(() => workspace.requests.length).toBe(before + 2 + parts.length);
      await expect(archiveButton(page)).toBeFocused();
    });

    test('reports an archiving whose connection dropped as unknown, and never repeats it', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      let attempts = 0;
      await page.route(`**/organizations/${AURORA.id}/projects/${PORTAL_ID}`, (route) => {
        if (route.request().method() !== 'DELETE') {
          return route.fallback();
        }
        attempts += 1;
        return route.abort('connectionreset');
      });

      await archiveButton(page).click();
      await confirm(page);

      await expect(page.locator('.nx-toast--danger')).toContainText(
        'não sabemos se a alteração foi salva',
      );
      expect(attempts).toBe(1);
      // The page reads the project again, which is how the person finds out.
      await expect(facts(page)).toContainText('Ativo');
      expect(workspace.changes()).toEqual([]);
    });

    test('shows the suspension when the organization was suspended meanwhile', async ({ page }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('DELETE', PORTAL_ROUTE, problem(403, 'tenant.suspended'));

      await archiveButton(page).click();
      await confirm(page);

      await expect(title(page)).toHaveText(`${AURORA.name} está suspensa`);
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(page.locator('main')).toBeFocused();
    });
  });

  // --------------------------------------------------------------------------- participants

  test.describe('adding participants', () => {
    test('offers the people of the organization, marks who already participates and adds one by one', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page);

      await addButton(page).click();

      await expect(dialog(page)).toHaveAccessibleName(
        'Adicionar participantes a Portal do cliente',
      );
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      expect(await namesIn(candidateList(page))).toEqual([
        'Bruno Lima',
        'Ana Souza',
        'Carla Mendes',
        'Davi Rocha',
        `Pessoa (final ${UNNAMED.identityId.slice(-4)})`,
      ]);
      for (const name of ['Bruno Lima', 'Carla Mendes', 'Davi Rocha']) {
        await expect(entry(candidateList(page), name)).toContainText('Já participa');
        await expect(entry(candidateList(page), name).getByRole('button')).toHaveCount(0);
      }
      await expectAccessible(page);

      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();

      await expect(dialog(page).locator('[aria-live="polite"]').first()).toContainText(
        'Ana Souza agora participa de Portal do cliente.',
      );
      await expect(entry(candidateList(page), 'Ana Souza')).toContainText('Já participa');
      // The dialog stays open for the next person.
      await dialog(page)
        .getByRole('button', { name: `Adicionar Pessoa (final ${UNNAMED.identityId.slice(-4)})` })
        .click();
      await expect(candidateList(page).getByRole('button')).toHaveCount(0);

      await dialog(page).getByRole('button', { name: 'Concluir' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(participantList(page).getByRole('listitem')).toHaveCount(5);
      await expect(entry(participantList(page), 'Ana Souza')).toBeVisible();
      await expect(addButton(page)).toBeFocused();
      expect(workspace.changes()).toEqual([
        {
          method: 'PUT',
          resource: `${PORTAL_ROUTE}/members/${ANA.identityId}`,
          body: null,
          csrf: CSRF_TOKEN,
          ifMatch: null,
        },
        {
          method: 'PUT',
          resource: `${PORTAL_ROUTE}/members/${UNNAMED.identityId}`,
          body: null,
          csrf: CSRF_TOKEN,
          ifMatch: null,
        },
      ]);
      console.expectClean();
    });

    test('reads nothing again when the dialog is closed without an addition', async ({ page }) => {
      const workspace = await openAs(page);

      await addButton(page).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      const before = workspace.requests.length;
      await dialog(page).getByRole('button', { name: 'Concluir' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.requests).toHaveLength(before);
    });

    test('says, inside the dialog, that a person is no longer a member of the organization', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('PUT', /\/members\//, problem(404, 'project.member_not_found'));

      await addButton(page).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      // The person left the organization while the dialog was open.
      workspace.collaborators.splice(
        workspace.collaborators.findIndex(({ identityId }) => identityId === ANA.identityId),
        1,
      );
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();

      await expect(dialog(page).getByRole('alert')).toContainText(
        'Esta pessoa não participa mais da organização',
      );
      // The list of people is read again and no longer offers that person.
      await expect(entry(candidateList(page), 'Ana Souza')).toHaveCount(0);
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(4);
      expect(workspace.participants[PORTAL_ID]).toHaveLength(3);
    });

    test('closes and says why when the project was archived meanwhile', async ({ page }) => {
      const workspace = await openAs(page);

      await addButton(page).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();

      await expect(toast(page, 'Este projeto está arquivado')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(facts(page)).toContainText('Arquivado');
      await expect(addButton(page)).toBeHidden();
      await expect(page.locator('main')).toBeFocused();
      expect(workspace.participants[PORTAL_ID]).toHaveLength(3);
    });

    test('shows a failure to read the people inside the dialog, with a way to try again', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext(
        'GET',
        '/collaborators',
        problem(503, 'platform.dependency_unavailable'),
      );

      await addButton(page).click();

      await expect(dialog(page).getByRole('alert')).toContainText('Código de suporte');
      await dialog(page).getByRole('button', { name: 'Tentar novamente' }).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
    });

    test('pages through the people of an organization larger than one page', async ({ page }) => {
      const many = Array.from({ length: 30 }, (_, index) => ({
        identityId: `d3000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
        displayName: `Pessoa ${String(index + 1).padStart(2, '0')}`,
      }));
      await openAs(page, { state: { collaborators: [BRUNO, CARLA, DAVI, ...many] } });

      await addButton(page).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(25);
      await dialog(page)
        .getByRole('navigation', { name: 'Páginas: Pessoas da organização' })
        .getByRole('button', { name: 'Próxima' })
        .click();

      await expect(candidateList(page).getByRole('listitem')).toHaveCount(8);
      await expect(dialog(page).getByRole('button', { name: 'Adicionar Pessoa 30' })).toBeVisible();
    });

    test('marks nobody in a project with more participants than it reads, and still adds', async ({
      page,
    }) => {
      // The dialog reads at most ten of the largest pages to know who already participates. Past
      // that it marks nobody, which is safe: adding who already participates changes nothing.
      const [bruno] = participants()[PORTAL_ID];
      const crowd = Array.from({ length: 1001 }, (_, index) => ({
        identityId: `d3000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
        assignedAt: '2027-01-10T12:00:00Z',
      }));
      const workspace = await openAs(page, {
        state: { participants: { ...participants(), [PORTAL_ID]: [bruno, ...crowd] } },
      });

      const largestPages = () =>
        workspace.requests.filter(
          ({ method, resource }) =>
            method === 'GET' &&
            resource.startsWith(`/projects/${PORTAL_ID}/members?`) &&
            resource.includes('limit=100'),
        ).length;
      // The filter of the tasks reads under the same bound when the page opens.
      await expect.poll(largestPages).toBe(10);

      await addButton(page).click();

      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      await expect(dialog(page).getByText('Já participa')).toHaveCount(0);
      expect(largestPages()).toBe(20);

      // Adding who is already there is answered as done, and the dialog says so.
      await dialog(page).getByRole('button', { name: 'Adicionar Bruno Lima' }).click();
      await expect(dialog(page)).toContainText('Bruno Lima agora participa de Portal do cliente.');
    });

    test('tells on the page about an addition that failed after the dialog was left', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      const held = workspace.hold(
        'PUT',
        /\/members\//,
        problem(503, 'platform.dependency_unavailable'),
      );

      await addButton(page).click();
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();
      await dialog(page).getByRole('button', { name: 'Concluir' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      const before = workspace.requests.length;
      held.release();

      // Said where the person now is, and the list is read again: it does not have the person.
      await expect(page.locator('.nx-toast--danger')).toHaveCount(1);
      await expect.poll(() => workspace.requests.length).toBeGreaterThan(before);
      await expect(participantList(page).getByRole('listitem')).toHaveCount(3);
    });

    test('brings the page up to date when an addition ends after the dialog was left', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      const held = workspace.hold('PUT', /\/members\//);

      await addButton(page).click();
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();
      await dialog(page).getByRole('button', { name: 'Concluir' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      held.release();

      await expect(entry(participantList(page), 'Ana Souza')).toBeVisible();
      await expect(page.locator('.nx-toast--danger')).toHaveCount(0);
    });

    test('shows the suspension when adding finds that the organization was suspended', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      workspace.refuseNext('PUT', /\/members\//, problem(403, 'tenant.suspended'));

      await addButton(page).click();
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();

      await expect(title(page)).toHaveText(`${AURORA.name} está suspensa`);
      await expect(page.locator('.modal')).toHaveCount(0);
    });

    test('keeps the keyboard inside the dialog', async ({ page, isMobile }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      await openAs(page);
      await addButton(page).click();
      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      // The dialog takes the focus when it has finished opening; the keys wait for that.
      await expect(dialog(page).getByRole('button', { name: 'Concluir' })).toBeFocused();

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
  });

  test.describe('removing a participant', () => {
    test('asks first, saying what happens to the tasks, and removes once', async ({ page }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page);

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();

      const question = dialog(page);
      await expect(question).toHaveAccessibleName('Remover Carla Mendes do projeto?');
      await expect(question).toContainText(
        'as tarefas atribuídas a ela nele ficam sem responsável',
      );
      await expect(question).toContainText('Ela continua na organização');
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expectAccessible(page);
      expect(workspace.changes()).toEqual([]);

      await question.getByRole('button', { name: 'Remover do projeto' }).click();

      await expect(toast(page, 'Participante removido')).toContainText(
        'Carla Mendes não participa mais de Portal do cliente.',
      );
      await expect(participantList(page).getByRole('listitem')).toHaveCount(2);
      await expect(entry(participantList(page), 'Carla Mendes')).toHaveCount(0);
      await expect(participantList(page)).toBeFocused();
      expect(workspace.changes()).toEqual([
        {
          method: 'DELETE',
          resource: `${PORTAL_ROUTE}/members/${CARLA.identityId}`,
          body: null,
          csrf: CSRF_TOKEN,
          ifMatch: null,
        },
      ]);
      console.expectClean();
    });

    test('removes nobody when the question is answered with no', async ({ page }) => {
      const workspace = await openAs(page);

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('button', { name: 'Remover Carla Mendes' })).toBeFocused();
      expect(workspace.changes()).toEqual([]);
    });

    test('lets a proprietário leave the project and keep reading it', async ({ page }) => {
      const workspace = await openAs(page);

      await page.getByRole('button', { name: 'Sair do projeto' }).click();

      await expect(dialog(page)).toHaveAccessibleName('Sair do projeto Portal do cliente?');
      await expect(dialog(page)).toContainText(
        'Você continua a ver o projeto, porque o seu papel lê todos os projetos da organização.',
      );
      await dialog(page).getByRole('button', { name: 'Sair do projeto' }).click();

      await expect(toast(page, 'Você saiu do projeto')).toContainText(
        'Você não participa mais de Portal do cliente.',
      );
      await expect(page).toHaveURL(PORTAL);
      // The list is read again after the notice.
      await expect
        .poll(() => namesIn(participantList(page)))
        .toEqual(['Carla Mendes', 'Davi Rocha']);
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}/members/${BRUNO.identityId}`]);
    });

    test('tells a gestor that leaving takes the project away, and goes to the list afterwards', async ({
      page,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });

      await page.getByRole('button', { name: 'Sair do projeto' }).click();

      await expect(dialog(page)).toContainText(
        'Com o papel de gestor, você deixa de ver o projeto: para voltar, outra pessoa precisa adicionar você.',
      );
      await dialog(page).getByRole('button', { name: 'Sair do projeto' }).click();

      await expect(page).toHaveURL(`/projects?organization=${AURORA.id}`);
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}/members/${BRUNO.identityId}`]);
    });

    test('says that the role no longer allows it, and reads the page again', async ({ page }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });
      workspace.refuseNext(
        'DELETE',
        /\/members\//,
        problem(403, 'authorization.permission_denied'),
      );

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();

      await expect(toast(page, 'Seu papel não permite esta alteração')).toBeVisible();
      await expect(participantList(page).getByRole('listitem')).toHaveCount(3);
      expect(workspace.participants[PORTAL_ID]).toHaveLength(3);
    });

    test('shows "project not found" when the removal finds that the project is gone for the person', async ({
      page,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER' });
      workspace.refuseNext('DELETE', /\/members\//, problem(404, 'project.not_found'));

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();

      await expect(title(page)).toHaveText('Não encontramos este projeto');
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(page.locator('main')).toBeFocused();
    });
  });

  test('pages through the participants of a project with more than one page of them', async ({
    page,
  }) => {
    const many = Array.from({ length: 30 }, (_, index) => ({
      identityId: `d3000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
      assignedAt: '2027-01-10T12:00:00Z',
    }));
    const workspace = await openAs(page, {
      state: { participants: { ...participants(), [PORTAL_ID]: many } },
    });
    const paging = page.getByRole('navigation', { name: 'Páginas: Participantes do projeto' });

    await expect(participantList(page).getByRole('listitem')).toHaveCount(25);
    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(participantList(page).getByRole('listitem')).toHaveCount(5);

    // The names are asked for once: the list of people was read to its end the first time.
    expect(
      workspace.requests.filter(({ resource }) => resource.startsWith('/collaborators')),
    ).toHaveLength(1);
  });

  // ------------------------------------------------------------------- the whole page, again

  test('writes the summary again only when the project changed', async ({ page }) => {
    const workspace = await openAs(page);
    // The summary is in the region of the page that announces its content: what is written there
    // again is read aloud again by a screen reader, even when it says the same.
    await page.evaluate(() => {
      globalThis.rewritten = [];
      for (const part of document.querySelectorAll(
        'h1, .nx-project__facts, .nx-project__description',
      )) {
        new MutationObserver(() => globalThis.rewritten.push(part.className)).observe(part, {
          childList: true,
          characterData: true,
          subtree: true,
        });
      }
    });
    const rewritten = () => page.evaluate(() => globalThis.rewritten);

    await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
    await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();
    await expect(participantList(page).getByRole('listitem')).toHaveCount(2);
    expect(await rewritten()).toEqual([]);

    await editButton(page).click();
    await nameField(page).fill('Portal 2.0');
    await save(page);
    await expect(title(page)).toHaveText('Portal 2.0');
    expect(await rewritten()).not.toContain('nx-project__description');
    expect(workspace.changes()).toHaveLength(2);
  });

  test('shows "project not found" when a later read no longer finds the project', async ({
    page,
  }) => {
    const workspace = await openAs(page, { role: 'MANAGER' });
    // Removed from the project by somebody else: the next read of anything of it is refused.
    workspace.refuseNext('DELETE', /\/members\//, problem(403, 'authorization.permission_denied'));
    workspace.refuseNext('GET', PORTAL_ROUTE, problem(404, 'project.not_found'));

    await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
    await dialog(page).getByRole('button', { name: 'Remover do projeto' }).click();

    await expect(title(page)).toHaveText('Não encontramos este projeto');
    // The participants are not asked for after the project was found gone.
    const after = workspace.requests.map(({ resource }) => resource);
    expect(after.at(-1)).toBe(PORTAL_ROUTE);
  });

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

    await editButton(page).click();
    await nameField(page).fill('Portal 2.0');
    await save(page);
    await expect(toast(page, 'Projeto atualizado')).toBeVisible();
    await addButton(page).click();
    await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();
    await dialog(page).getByRole('button', { name: 'Concluir' }).click();
    await expect(entry(participantList(page), 'Ana Souza')).toBeVisible();

    expect([...asked]).toEqual([AURORA.id]);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await openAs(page);

    await expectAccessible(page);
  });

  test('names every button of the page so that two are never the same', async ({ page }) => {
    await openAs(page);

    const names = await page
      .locator('main')
      .getByRole('button')
      .evaluateAll((buttons) =>
        buttons
          .filter((button) => button.checkVisibility())
          .map((button) => button.getAttribute('aria-label') ?? button.textContent.trim()),
      );

    expect(new Set(names).size).toBe(names.length);
    expect(names).toEqual(
      expect.arrayContaining(['Editar', 'Arquivar', 'Adicionar participantes', 'Sair do projeto']),
    );
  });

  test('never scrolls sideways, with a name and a description longer than the screen', async ({
    page,
  }) => {
    const long = 'Reestruturação-completa-do-atendimento-ao-cliente-corporativo-'.repeat(2);
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    Object.assign(portalOf(workspace), { name: long, description: `${long}${long}` });

    await page.goto(PORTAL);
    await expect(title(page)).toHaveText(long);

    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
  });
});
