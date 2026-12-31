/**
 * Um projeto de uma organização (`/project?organization=<id>&project=<id>`): o que cada papel
 * recebe, a edição com o que acontece quando outra pessoa mudou o projeto nesse meio tempo, o
 * arquivamento, os participantes e o histórico. As tarefas do projeto têm o seu próprio arquivo (tasks.spec.js).
 * O backend é simulado e guarda estado entre as requisições (tests/e2e/support/workspace.js): um
 * projeto tem versão, e uma alteração feita sobre uma que não é mais a atual é recusada com `412`,
 * como o real faz.
 *
 * A regra pela qual estes testes existem: nada do que uma pessoa digitou se perde, e nada do que
 * outra fez é sobrescrito sem que a pessoa tenha visto. O que eles não provam é que o backend
 * recusa a versão antiga; isso é provado pelas suítes do próprio backend e, de ponta a ponta, por
 * tests/e2e/runtime/projects.spec.js.
 */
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
import { pressToClose } from '../support/dialogs.js';
import { ANA, BRUNO, CARLA, DAVI, UNNAMED } from '../support/people.js';
import { expect, test } from '../support/test.js';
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
 * Abre a página de um projeto como quem está com a sessão aberta, com um papel na organização.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] o papel de quem está com a sessão aberta
 * @param {string} [options.projectId] o projeto do endereço
 * @param {object} [options.state] o estado do backend simulado
 * @returns {Promise<Awaited<ReturnType<typeof simulateWorkspace>>>} o backend simulado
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
const historyRegion = (page) => page.getByRole('region', { name: 'Histórico' });
const historyList = (page) => page.getByRole('list', { name: 'Histórico do projeto' });
/** O que cada registro do histórico na tela diz, em ordem, sem a data. */
const storyOf = (page) => historyList(page).locator('.nx-activity__text');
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

/** Os nomes das pessoas de uma lista na tela, em ordem. */
const namesIn = (list) => list.locator('.nx-people__name > span:first-child').allTextContents();

/** O item de uma pessoa em uma lista. */
const entry = (list, name) => list.getByRole('listitem').filter({ hasText: name });

/** As alterações que a página pediu, como `MÉTODO recurso`. */
const changesOf = (workspace) =>
  workspace.changes().map(({ method, resource }) => `${method} ${resource}`);

/**
 * As leituras das tarefas, dos participantes e do histórico, em qualquer ordem: o que se segue a uma
 * leitura do projeto feita por quem o gerencia. A página abre no quadro, uma leitura por coluna, onde as colunas cabem, e na lista nos
 * outros casos (tasks.spec.js). O filtro das tarefas oferece todo participante, e a lista de
 * participantes mostra uma página deles.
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
    'history?limit=25',
  ]
    .map((read) => `GET ${PORTAL_ROUTE}/${read}`)
    .sort();

/** Requisições como `MÉTODO recurso`, em ordem alfabética. */
const sorted = (requests) => requests.map(({ method, resource }) => `${method} ${resource}`).sort();

/** O projeto simulado do endereço. */
const portalOf = (workspace) => workspace.projects.find(({ id }) => id === PORTAL_ID);

test.describe('project page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  // ----------------------------------------------------------------------------- o que um papel vê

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
    // A quebra de linha da descrição é mantida.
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

    // O projeto primeiro, depois cada parte dele e os nomes das pessoas: uma leitura de cada,
    // embora os nomes sejam pedidos por várias partes ao mesmo tempo.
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

    // O nome da própria pessoa vem da sessão; os outros se distinguem pelo identificador.
    expect(await namesIn(participantList(page))).toEqual([
      'Bruno Lima',
      `Pessoa (final ${CARLA.identityId.slice(-4)})`,
      `Pessoa (final ${DAVI.identityId.slice(-4)})`,
    ]);
    // Visível, e não só no documento: a linha fica escondida quando não há o que explicar.
    await expect(
      page.getByText(
        'Com o papel de leitor, você vê cada participante pelo final do identificador',
      ),
    ).toBeVisible();
    await expect(editButton(page)).toHaveCount(0);
    await expect(addButton(page)).toHaveCount(0);
    // A lista de colaboradores seria recusada a este papel, então nunca é pedida.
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
    // Quem nunca entrou com um nome se distingue pelo final do identificador.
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
    // Criado e nunca alterado: só uma data vale a pena mostrar.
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
    // A remoção continua oferecida, nomeada pelo que a lista mostra.
    await expect(
      page.getByRole('button', { name: `Remover Pessoa (final ${CARLA.identityId.slice(-4)})` }),
    ).toBeVisible();
  });

  // ------------------------------------------------------------------ o que o endereço pode nomear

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
    // A organização continua lá: as seções dela ficam, e o título ainda a nomeia.
    await expect(
      page.getByRole('navigation', { name: 'Seções da organização' }).getByRole('link'),
    ).toHaveText(['Visão geral', 'Projetos', 'Membros', 'Plano', 'Auditoria', 'Configurações']);
    await expect(page).toHaveTitle(`Projeto · ${AURORA.name} · Nexus`);
    // O projeto foi pedido uma vez, e nada do que pertence a ele.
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
    // O nome também chega aos títulos dos diálogos.
    await archiveButton(page).click();
    await expect(dialog(page)).toHaveAccessibleName(`Arquivar o projeto ${markup}?`);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await addButton(page).click();
    await expect(dialog(page)).toHaveAccessibleName(`Adicionar participantes a ${markup}`);

    await expect(page.locator('main img, .modal img, main b, .modal b')).toHaveCount(0);
    expect(await page.evaluate(() => window.nxInjected)).toBeUndefined();
    console.expectClean();
  });

  // ---------------------------------------------------------------------------------------- edição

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

      // A descrição não foi tocada, então não é enviada: não pode sobrescrever nada.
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
        // Fora do diálogo, no fundo.
        await page.mouse.click(5, 5);
      }
      await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
      held.release();

      await expect(toast(page, 'Projeto atualizado')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.changes()).toHaveLength(1);
    });

    // ----------------------------------------------- outra pessoa mudou o projeto nesse meio tempo

    test.describe('when somebody else changed the project meanwhile', () => {
      test('keeps what was typed, shows the current value next to it, and saves only when asked again', async ({
        page,
      }) => {
        const console = watchConsole(page);
        const workspace = await openAs(page);

        await editButton(page).click();
        await nameField(page).fill('Portal 2.0');
        // Alguém renomeia o projeto com o formulário aberto.
        workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
        await save(page);

        // A mudança foi recusada, e a pessoa é avisada de que ela não está salva.
        const refusal = dialog(page).getByRole('alert');
        await expect(refusal).toContainText('O projeto mudou enquanto você editava');
        await expect(refusal).toContainText('Suas alterações ainda não foram salvas.');
        await expect(versionNotice(page)).toBeVisible();
        // O que foi digitado fica; o valor atual aparece ao lado, não por cima.
        await expect(nameField(page)).toHaveValue('Portal 2.0');
        await expect(versionNotice(page)).toContainText(
          'Outra pessoa alterou o mesmo que você. O que você escreveu continua nos campos, e a versão atual é esta:',
        );
        await expect(versionNotice(page).locator('dt')).toHaveText(['Nome atual']);
        await expect(versionNotice(page).locator('dd')).toHaveText(['Portal de clientes']);
        await expect(versionNotice(page)).toContainText(
          'Salvar de novo substitui a versão atual pelo que você escreveu.',
        );
        // Toda frase do aviso, e nada mais: uma lista exata também pega o que a busca por uma frase
        // não pega, como um valor que não é texto escrito como se fosse.
        await expect
          .poll(() =>
            versionNotice(page).evaluate((notice) =>
              Array.from(notice.childNodes, (node) =>
                node.nodeType === Node.TEXT_NODE ? node.data : node.localName,
              ),
            ),
          )
          .toEqual(['p', 'dl', 'p', 'button']);
        // A página atrás do diálogo também mostra a versão atual.
        await expect(title(page)).toHaveText('Portal de clientes');
        // Nada foi sobrescrito, e nada foi enviado de novo pela página por conta própria.
        expect(portalOf(workspace).name).toBe('Portal de clientes');
        expect(changesOf(workspace)).toEqual([`PATCH ${PORTAL_ROUTE}`]);
        await expectAccessible(page);

        // Só um segundo salvamento, feito depois de ver o outro valor, o substitui.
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
        // Alguém reescreve a descrição, em que esta pessoa não mexeu.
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
        // A descrição da outra pessoa sobreviveu: ela nunca fez parte do que esta enviou.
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
        // Um espaço não separável no fim, como uma colagem de documento deixa: a API o guarda, e
        // aparar no navegador o remove.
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

        // Não é um conflito: esta pessoa nunca mexeu na descrição.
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
        // A versão se moveu sem mudança no nome nem na descrição: a outra pessoa escreveu uma
        // descrição e a desfez.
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

        // O próximo salvamento encontra a mesma recusa, e desta vez a versão atual é lida.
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
        // Arquivado entre a recusa da versão e a leitura da que está em vigor.
        workspace.refuseNext('PATCH', PORTAL_ROUTE, problem(412, 'project.version_mismatch'));
        workspace.changedElsewhere(PORTAL_ID, {
          name: 'Portal de clientes',
          status: 'ARCHIVED',
        });
        await save(page);

        await expect(versionNotice(page)).toHaveText(
          'O projeto foi arquivado e não pode mais ser alterado. O que você escreveu continua nos campos, para copiar se precisar.',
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
        // A página atrás já diz isso.
        await expect(facts(page)).toContainText('Arquivado');
        expect(portalOf(workspace).name).toBe('Portal do cliente');

        // O controle que abriu o diálogo se foi com as mudanças: o foco fica na região principal em
        // vez de cair no documento.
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
      // O projeto e, depois dele, as suas partes.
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

  // ---------------------------------------------------------------------------------- arquivamento

  test.describe('archiving the project', () => {
    const confirm = (page) => pressToClose(dialog(page), 'Arquivar projeto');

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
      // A resposta segura tem o foco.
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
      // O controle que foi usado se foi: o foco fica na região principal.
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
      await pressToClose(dialog(page), 'Cancelar');

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(archiveButton(page)).toBeFocused();
      await expect(facts(page)).toContainText('Ativo');
      expect(workspace.changes()).toEqual([]);
    });

    test('leaves the focus on the page when the button that asked is gone', async ({ page }) => {
      const workspace = await openAs(page);
      // Uma leitura do projeto está a caminho com a pergunta na tela, e traz a notícia de que
      // alguém o arquivou: o botão que abriu a pergunta fica escondido.
      const held = workspace.hold('GET', PORTAL_ROUTE);
      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await pressToClose(dialog(page), 'Remover do projeto');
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
      // Alguém renomeia o projeto com a pergunta na tela.
      workspace.changedElsewhere(PORTAL_ID, { name: 'Portal de clientes' });
      await confirm(page);

      await expect(toast(page, 'O projeto mudou antes do arquivamento')).toContainText(
        'Este pedido não foi aplicado, porque o projeto mudou depois da versão que você viu. Confira a versão atual e arquive de novo se ainda fizer sentido.',
      );
      await expect(title(page)).toHaveText('Portal de clientes');
      await expect(facts(page)).toContainText('Ativo');
      expect(portalOf(workspace).status).toBe('ACTIVE');
      // Pedido uma vez, nunca repetido pela página.
      expect(changesOf(workspace)).toEqual([`DELETE ${PORTAL_ROUTE}`]);
      await expect(archiveButton(page)).toBeEnabled();

      // A segunda decisão é tomada sobre a versão que está na tela agora.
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
        'Ele foi arquivado antes deste pedido e fica só para consulta.',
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
      // O projeto, as partes dele e os nomes: chegou tudo o que a abertura pede.
      await expect.poll(() => workspace.requests.length).toBe(parts.length + 2);
      workspace.refuseNext('DELETE', PORTAL_ROUTE, problem(403, 'authorization.permission_denied'));
      const before = workspace.requests.length;

      await archiveButton(page).click();
      await confirm(page);

      await expect(toast(page, 'Seu papel não permite esta alteração')).toContainText(
        'Nada foi alterado.',
      );
      await expect(facts(page)).toContainText('Ativo');
      // A alteração recusada, depois o projeto e as suas partes de novo.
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
        'O projeto não foi arquivado até agora',
      );
      expect(attempts).toBe(1);
      // A página lê o projeto de novo, e é o que ela encontra que decide o texto do aviso.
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

  // --------------------------------------------------------------------------------- participantes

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
      // O diálogo continua aberto para a próxima pessoa.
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
      // A pessoa saiu da organização com o diálogo aberto.
      workspace.collaborators.splice(
        workspace.collaborators.findIndex(({ identityId }) => identityId === ANA.identityId),
        1,
      );
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();

      await expect(dialog(page).getByRole('alert')).toContainText(
        'Esta pessoa não participa mais da organização',
      );
      // A lista de pessoas é lida de novo e não oferece mais essa.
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
      // O diálogo lê no máximo dez das maiores páginas para saber quem já participa. Passado disso
      // não marca ninguém, o que é seguro: adicionar quem já participa não muda nada.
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
      // O filtro das tarefas lê dentro do mesmo limite quando a página abre.
      await expect.poll(largestPages).toBe(10);

      await addButton(page).click();

      await expect(candidateList(page).getByRole('listitem')).toHaveCount(5);
      await expect(dialog(page).getByText('Já participa')).toHaveCount(0);
      expect(largestPages()).toBe(20);

      // Adicionar quem já está lá é respondido como feito, e o diálogo diz isso.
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

      // Dito onde a pessoa está agora, e a lista é lida de novo: ela não tem a pessoa.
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
      // O diálogo recebe o foco quando termina de abrir; as teclas esperam por isso.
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

      await pressToClose(question, 'Remover do projeto');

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
      await pressToClose(dialog(page), 'Cancelar');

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
      await pressToClose(dialog(page), 'Sair do projeto');

      await expect(toast(page, 'Você saiu do projeto')).toContainText(
        'Você não participa mais de Portal do cliente.',
      );
      await expect(page).toHaveURL(PORTAL);
      // A lista é lida de novo depois do aviso.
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
      await pressToClose(dialog(page), 'Sair do projeto');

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
      await pressToClose(dialog(page), 'Remover do projeto');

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
      await pressToClose(dialog(page), 'Remover do projeto');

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

    // Os nomes são pedidos uma vez: a lista de pessoas foi lida até o fim na primeira.
    expect(
      workspace.requests.filter(({ resource }) => resource.startsWith('/collaborators')),
    ).toHaveLength(1);
  });

  // --------------------------------------------------------------------- a página inteira, de novo

  test('writes the summary again only when the project changed', async ({ page }) => {
    const workspace = await openAs(page);
    // O resumo fica na região da página que anuncia o seu conteúdo: o que é escrito ali de novo é
    // lido em voz alta de novo por um leitor de tela, mesmo quando diz a mesma coisa.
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
    await pressToClose(dialog(page), 'Remover do projeto');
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
    // Removido do projeto por outra pessoa: a próxima leitura de qualquer coisa dele é recusada.
    workspace.refuseNext('DELETE', /\/members\//, problem(403, 'authorization.permission_denied'));
    workspace.refuseNext('GET', PORTAL_ROUTE, problem(404, 'project.not_found'));

    await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
    await pressToClose(dialog(page), 'Remover do projeto');

    await expect(title(page)).toHaveText('Não encontramos este projeto');
    // Os participantes não são pedidos depois que o projeto se mostrou inexistente.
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

  // ------------------------------------------------------------------------------------- histórico

  test.describe('history', () => {
    test('tells what happened to the project, from its creation on, by whom and when', async ({
      page,
    }) => {
      await openAs(page);

      await expect(storyOf(page)).toHaveText([
        'Você criou o projeto',
        'Você adicionou Carla Mendes ao projeto',
        // Quem saiu da organização não tem mais nome para mostrar.
        'Você adicionou Pessoa (final ae05) ao projeto',
        'Carla Mendes editou o nome ou a descrição',
        'Carla Mendes adicionou Davi Rocha ao projeto',
        'Ana Souza retirou Pessoa (final ae05) do projeto',
        'Ana Souza editou o nome ou a descrição',
      ]);
      const first = historyList(page).getByRole('listitem').first();
      await expect(first.locator('time')).toHaveAttribute('datetime', '2027-01-08T12:00:00.000Z');
      await expect(first.locator('time')).toContainText('8 de jan. de 2027');
      // O que o histórico não conta é dito junto dele.
      await expect(historyRegion(page)).toContainText('As mudanças nas tarefas não aparecem aqui.');
      await expectAccessible(page);
    });

    for (const role of ['ADMIN', 'MANAGER']) {
      test(`is shown to the role ${role}`, async ({ page }) => {
        await openAs(page, { role });

        await expect(storyOf(page)).toHaveCount(7);
      });
    }

    for (const role of ['MEMBER', 'VIEWER']) {
      test(`is neither shown nor asked for with the role ${role}`, async ({ page }) => {
        const workspace = await openAs(page, { role });

        await expect(page.getByRole('heading', { level: 2, name: 'Participantes' })).toBeVisible();
        await expect(historyRegion(page)).toHaveCount(0);
        expect(workspace.requests.map(({ resource }) => resource)).not.toContainEqual(
          expect.stringContaining('/history'),
        );
      });
    }

    test('stays readable in an archived project, and ends with the archiving', async ({ page }) => {
      await openAs(page, { projectId: ARCHIVE_ID });

      await expect(storyOf(page)).toHaveText([
        'Você criou o projeto',
        `Você adicionou Pessoa (final ${UNNAMED.identityId.slice(-4)}) ao projeto`,
        'Ana Souza arquivou o projeto',
      ]);
    });

    test('gains an entry for each change made on the page', async ({ page }) => {
      const workspace = await openAs(page);
      await expect(storyOf(page)).toHaveCount(7);

      // A edição não relê o resto da página: só o histórico, que ganhou um registro.
      const before = workspace.requests.length;
      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);
      await expect(storyOf(page).last()).toHaveText('Você editou o nome ou a descrição');
      await expect(storyOf(page)).toHaveCount(8);
      expect(sorted(workspace.requests.slice(before))).toEqual([
        `GET ${PORTAL_ROUTE}/history?limit=25`,
        `PATCH ${PORTAL_ROUTE}`,
      ]);

      await addButton(page).click();
      await dialog(page).getByRole('button', { name: 'Adicionar Ana Souza' }).click();
      await dialog(page).getByRole('button', { name: 'Concluir' }).click();
      await expect(storyOf(page).last()).toHaveText('Você adicionou Ana Souza ao projeto');

      await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
      await pressToClose(dialog(page), 'Remover do projeto');
      await expect(storyOf(page).last()).toHaveText('Você retirou Carla Mendes do projeto');

      await page.getByRole('button', { name: 'Sair do projeto' }).click();
      await pressToClose(dialog(page), 'Sair do projeto');
      await expect(storyOf(page).last()).toHaveText('Você saiu do projeto');

      await archiveButton(page).click();
      await pressToClose(dialog(page), 'Arquivar projeto');
      await expect(storyOf(page).last()).toHaveText('Você arquivou o projeto');
      await expect(storyOf(page)).toHaveCount(12);
    });

    test('shows who changed the project when an edition finds another version', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      await expect(storyOf(page)).toHaveCount(7);

      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      workspace.changedElsewhere(PORTAL_ID, { description: 'Descrição escrita por outra pessoa.' });
      await save(page);

      await expect(versionNotice(page)).toBeVisible();
      await expect(storyOf(page)).toHaveCount(8);
      await expect(storyOf(page).last()).toHaveText('Ana Souza editou o nome ou a descrição');
    });

    test('is read page by page, with the keyboard, without losing the focus', async ({ page }) => {
      const events = Array.from({ length: 30 }, (_, index) => ({
        id: `f5000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
        occurredAt: new Date(Date.parse('2027-01-08T12:00:00Z') + index * 60_000).toISOString(),
        action: index === 0 ? 'project.created' : 'project.updated',
        actorId: (index === 0 ? BRUNO : ANA).identityId,
        memberId: null,
      }));
      const workspace = await openAs(page, { state: { history: { [PORTAL_ID]: events } } });
      await expect(storyOf(page)).toHaveCount(25);
      await expect(storyOf(page).first()).toHaveText('Você criou o projeto');

      const pages = page.getByRole('navigation', { name: 'Páginas: Histórico do projeto' });
      const next = pages.getByRole('button', { name: 'Próxima' });
      await next.focus();
      await page.keyboard.press('Enter');

      await expect(storyOf(page)).toHaveCount(5);
      await expect(historyRegion(page).locator(':focus')).toHaveCount(1);
      expect(workspace.requests.at(-1).resource).toBe(
        `${PORTAL_ROUTE}/history?limit=25&cursor=c25`,
      );

      await pages.getByRole('button', { name: 'Anterior' }).click();
      await expect(storyOf(page)).toHaveCount(25);
    });

    test('says that it could not be read, keeps the rest, and can be asked again', async ({
      page,
    }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);
      workspace.refuseNext(
        'GET',
        `${PORTAL_ROUTE}/history`,
        problem(503, 'platform.dependency_unavailable'),
      );
      await page.goto(PORTAL);

      await expect(historyRegion(page).getByRole('alert')).toBeVisible();
      await expect(participantList(page).getByRole('listitem')).toHaveCount(3);
      await expect(title(page)).toHaveText('Portal do cliente');

      await historyRegion(page).getByRole('button', { name: 'Tentar novamente' }).click();
      await expect(storyOf(page)).toHaveCount(7);
      await expect(historyRegion(page).getByRole('alert')).toHaveCount(0);
    });

    test('explains a refusal when the role stopped reading it with the page open', async ({
      page,
    }) => {
      const workspace = await openAs(page);
      await expect(storyOf(page)).toHaveCount(7);

      workspace.refuseNext(
        'GET',
        `${PORTAL_ROUTE}/history`,
        problem(403, 'authorization.permission_denied'),
      );
      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      // Os registros lidos com o papel anterior saem da tela junto com a permissão.
      await expect(historyRegion(page).getByRole('alert')).toContainText('Seu papel');
      await expect(storyOf(page)).toHaveCount(0);
      await expect(title(page)).toHaveText('Portal 2.0');
    });

    test('is not asked for when a change is answered after the page has nothing left to show', async ({
      page,
    }) => {
      await signedInWith(page);
      const workspace = await simulateWorkspace(page, AURORA.id);
      // A leitura dos participantes descobre que o projeto sumiu enquanto a edição está a caminho.
      const participants = workspace.hold(
        'GET',
        `${PORTAL_ROUTE}/members`,
        problem(404, 'project.not_found'),
      );
      await page.goto(PORTAL);
      await expect(storyOf(page)).toHaveCount(7);
      const edition = workspace.hold('PATCH', PORTAL_ROUTE);
      await editButton(page).click();
      await nameField(page).fill('Portal 2.0');
      await save(page);

      participants.release();
      await expect(title(page)).toHaveText('Não encontramos este projeto');
      const asked = () =>
        workspace.requests.filter(({ resource }) => resource.includes('/history')).length;
      const before = asked();
      const answered = page.waitForResponse((response) => response.request().method() === 'PATCH');
      edition.release();
      await answered;

      // O aviso é a última coisa que a resposta faz: com ele na tela, nada mais será pedido.
      await expect(page.getByText('Projeto atualizado')).toBeVisible();
      expect(asked()).toBe(before);
    });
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
    workspace.members.find(({ identityId }) => identityId === CARLA.identityId).displayName = long;

    await page.goto(PORTAL);
    await expect(title(page)).toHaveText(long);
    // Um nome assim também aparece no histórico, dentro de uma frase.
    await expect(storyOf(page).nth(1)).toContainText(long);

    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
  });
});
