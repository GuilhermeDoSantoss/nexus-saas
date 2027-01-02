/**
 * As tarefas de um projeto, na página do projeto (`/project?organization=…&project=…`): o quadro e
 * a lista, os filtros, o que cada papel recebe, a criação, a edição, as mudanças de situação, e o
 * que acontece quando outra pessoa mudou a tarefa nesse meio tempo.
 *
 * O backend é simulado e guarda estado entre as requisições (tests/e2e/support/workspace.js). Ele
 * julga uma mudança na ordem em que o real julga: o projeto, o ciclo de vida, o responsável e, por
 * último, a versão. As regras pelas quais estes testes existem:
 *
 * - tudo o que o mouse faz arrastando é feito com botões, no quadro e na lista;
 * - uma mudança que o ciclo de vida não permite nunca é oferecida;
 * - uma mudança que não foi feita nunca é enviada de novo pela página, e o que foi digitado fica.
 *
 * O que eles não provam é que o backend impõe qualquer uma delas; isso é provado pelas suítes do
 * próprio backend e, de ponta a ponta, por tests/e2e/runtime/tasks.spec.js.
 */
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  LUME,
  VERTICE,
  problem,
  sessionExpired,
  signedInWith,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { middleOf, pressAgain, pressToClose, slowDialogs } from '../support/dialogs.js';
import { ANA, BRUNO, CARLA, DAVI, ELISA, members } from '../support/people.js';
import { expect, test } from '../support/test.js';
import {
  ARCHIVE_ID,
  CAMPAIGN_ID,
  CREATED_TASK_ID,
  KICKOFF_ID,
  LOGIN_ID,
  PORTAL_ID,
  REPORT_ID,
  SURVEY_ID,
  participants,
  simulateWorkspace,
  tasks,
} from '../support/workspace.js';

const TASKS_ROUTE = `/projects/${PORTAL_ID}/tasks`;
const routeOf = (taskId) => `${TASKS_ROUTE}/${taskId}`;

const KICKOFF = 'Preparar a reunião de abertura';
const LOGIN = 'Revisar a tela de acesso';
const REPORT = 'Montar o relatório de entregas';
const CONTRACT = 'Validar o contrato com o jurídico';
const SURVEY = 'Ouvir os clientes atuais';
const PROTOTYPE = 'Testar o protótipo antigo';

/** As colunas do quadro, pelos nomes, com a situação que cada uma guarda. */
const COLUMNS = [
  ['A fazer', 'TODO'],
  ['Em andamento', 'IN_PROGRESS'],
  ['Bloqueadas', 'BLOCKED'],
  ['Concluídas', 'DONE'],
  ['Canceladas', 'CANCELED'],
];

const section = (page) => page.locator('section[aria-labelledby="tasks-title"]');
const board = (page) => page.getByRole('region', { name: 'Quadro de tarefas' });
const column = (page, name) => page.getByRole('list', { name: `Tarefas: ${name}` });
const taskList = (page) => page.getByRole('list', { name: 'Tarefas do projeto' });
const task = (page, title) =>
  section(page)
    .getByRole('listitem')
    .filter({ has: page.getByRole('button', { name: title, exact: true }) });
const titlesIn = (list) => list.locator('.nx-task__title').allTextContents();
const dialog = (page) => page.getByRole('dialog');
const toast = (page, text) => page.locator('.toast').filter({ hasText: text });
const createButton = (page) => page.getByRole('button', { name: 'Nova tarefa' });
const titleField = (page) => dialog(page).getByLabel('Título');
const descriptionField = (page) => dialog(page).getByLabel('Descrição (opcional)');
const assigneeSelect = (page) => dialog(page).getByLabel('Responsável');
const dueDateField = (page) => dialog(page).getByLabel('Prazo (opcional)');
const save = (page) => dialog(page).getByRole('button', { name: 'Salvar alterações' }).click();
const submitCreation = (page) => dialog(page).getByRole('button', { name: 'Criar tarefa' }).click();
const versionNotice = (page) => dialog(page).locator('.nx-version-notice');
const assigneeFilter = (page) => section(page).getByLabel('Responsável', { exact: true });
const statusFilter = (page) => section(page).getByLabel('Situação', { exact: true });
const peopleOffered = (select) => select.locator('option').allTextContents();

/** As alterações que a página pediu, como `MÉTODO recurso`. */
const changesOf = (workspace) =>
  workspace.changes().map(({ method, resource }) => `${method} ${resource}`);

/** Abre a página de um projeto e espera até as tarefas e as pessoas dele estarem na tela. */
async function openAs(
  page,
  { role = 'OWNER', projectId = PORTAL_ID, view = null, search = '', state = {} } = {},
) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const workspace = await simulateWorkspace(page, AURORA.id, {
    members: members(role),
    ...state,
  });
  const chosen = view === null ? '' : `&view=${view}`;
  await page.goto(`/project?organization=${AURORA.id}&project=${projectId}${chosen}${search}`);
  await settled(page);
  return workspace;
}

/** Espera até nada na página ainda estar sendo lido. */
async function settled(page) {
  await expect(page.getByRole('heading', { level: 2, name: 'Tarefas' })).toBeVisible();
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
}

/** Abre o diálogo de uma tarefa e espera até ela ser lida e ele terminar de abrir. */
async function openTask(page, title) {
  await page.getByRole('button', { name: title, exact: true }).click();
  await expect(dialog(page).getByRole('heading', { name: 'Descrição' })).toBeVisible();
  // O diálogo recebe o foco quando termina de abrir; as teclas esperam por isso.
  await expect(dialog(page)).toBeFocused();
}

/** Abre a edição de uma tarefa, pelo diálogo dela, com as pessoas já oferecidas. */
async function openEdition(page, title) {
  await openTask(page, title);
  await dialog(page).getByRole('button', { name: 'Editar tarefa' }).click();
  await expect(dialog(page)).toHaveAccessibleName('Editar tarefa');
  await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
}

/** Os nomes dos botões que mudam a situação, no diálogo de uma tarefa. */
const movesOffered = (page) =>
  dialog(page).getByRole('group', { name: 'Mudar a situação' }).getByRole('button');

test.describe('tasks of a project', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  // ------------------------------------------------------------------------- dois jeitos de vê-las

  test('opens on the board where its columns fit, and on the list elsewhere', async ({
    page,
    isMobile,
  }) => {
    await openAs(page);

    await expect(board(page)).toHaveCount(isMobile ? 0 : 1);
    await expect(taskList(page)).toHaveCount(isMobile ? 1 : 0);
    await expect(
      section(page).getByRole('radio', { name: isMobile ? 'Lista' : 'Quadro' }),
    ).toBeChecked();
    // Aberto pelo tamanho da tela e não por uma escolha: o endereço não diz qual.
    expect(new URL(page.url()).searchParams.has('view')).toBe(false);
  });

  test('shows on the board every state as a column, with its tasks and how many they are', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const workspace = await openAs(page, { view: 'board' });

    await expect(board(page).getByRole('heading', { level: 3 })).toHaveText([
      'A fazer22 tarefas',
      'Em andamento11 tarefa',
      'Bloqueadas11 tarefa',
      'Concluídas11 tarefa',
      'Canceladas11 tarefa',
    ]);
    expect(await titlesIn(column(page, 'A fazer'))).toEqual([KICKOFF, LOGIN]);
    expect(await titlesIn(column(page, 'Em andamento'))).toEqual([REPORT]);
    expect(await titlesIn(column(page, 'Bloqueadas'))).toEqual([CONTRACT]);
    expect(await titlesIn(column(page, 'Concluídas'))).toEqual([SURVEY]);
    expect(await titlesIn(column(page, 'Canceladas'))).toEqual([PROTOTYPE]);

    // Cada coluna tem a marca da cor com que a visão geral soma a mesma situação; a das canceladas,
    // que a soma não conta, é vazada.
    const marks = board(page).locator('.nx-board__mark');
    await expect(marks).toHaveClass([
      /nx-share--waiting$/,
      /nx-share--progress$/,
      /nx-share--blocked$/,
      /nx-share--done$/,
      /nx-board__mark--hollow$/,
    ]);
    expect(
      new Set(
        await marks.evaluateAll((nodes) =>
          nodes.map((node) => getComputedStyle(node).backgroundColor),
        ),
      ).size,
    ).toBe(COLUMNS.length);

    // Quem faz e até quando, e o que está atrasado: só o que ainda está por fazer.
    await expect(task(page, KICKOFF)).toContainText('Prazo: 10 de mar. de 2020');
    await expect(task(page, KICKOFF)).toContainText('Responsável: Bruno Lima (você)');
    await expect(task(page, KICKOFF).getByText('Atrasada')).toBeVisible();
    await expect(task(page, CONTRACT).getByText('Atrasada')).toBeVisible();
    await expect(task(page, REPORT)).toContainText('Responsável: Carla Mendes');
    await expect(task(page, REPORT).getByText('Atrasada')).toHaveCount(0);
    await expect(task(page, SURVEY)).toContainText('Prazo: 1 de fev. de 2020');
    await expect(task(page, SURVEY).getByText('Atrasada')).toHaveCount(0);
    await expect(task(page, LOGIN)).toContainText('Sem responsável');
    await expect(task(page, LOGIN)).not.toContainText('Prazo');

    // Uma leitura de cada coluna, peça a página o que mais pedir.
    expect(
      workspace.requests
        .map(({ resource }) => resource)
        .filter((resource) => resource.startsWith(TASKS_ROUTE))
        .sort(),
    ).toEqual(COLUMNS.map(([, status]) => `${TASKS_ROUTE}?status=${status}&limit=10`).sort());
    expect(workspace.changes()).toEqual([]);
    console.expectClean();
    await expectAccessible(page);
  });

  test('shows on the list the same tasks, with the state written on each', async ({ page }) => {
    const workspace = await openAs(page, { view: 'list' });

    expect(await titlesIn(taskList(page))).toEqual([
      KICKOFF,
      LOGIN,
      REPORT,
      CONTRACT,
      SURVEY,
      PROTOTYPE,
    ]);
    for (const [title, status] of [
      [KICKOFF, 'A fazer'],
      [REPORT, 'Em andamento'],
      [CONTRACT, 'Bloqueada'],
      [SURVEY, 'Concluída'],
      [PROTOTYPE, 'Cancelada'],
    ]) {
      await expect(task(page, title).getByText(status, { exact: true })).toBeVisible();
    }
    await expect(task(page, KICKOFF).getByText('Prazo:')).toBeVisible();
    await expect(task(page, KICKOFF).getByText('Atrasada')).toBeVisible();
    expect(
      workspace.requests.filter(({ resource }) => resource.startsWith(TASKS_ROUTE)),
    ).toHaveLength(1);
    await expectAccessible(page);
  });

  test('changes the view, keeps it in the address, and reads only what it shows', async ({
    page,
  }) => {
    const workspace = await openAs(page, { view: 'board' });
    const before = workspace.requests.length;

    // O controle está embaixo do rótulo, que é o que uma pessoa pressiona.
    await section(page).getByText('Lista', { exact: true }).click();
    await expect(taskList(page).getByRole('listitem')).toHaveCount(6);
    await expect(board(page)).toHaveCount(0);
    expect(new URL(page.url()).searchParams.get('view')).toBe('list');
    expect(workspace.requests.slice(before).map(({ resource }) => resource)).toEqual([
      `${TASKS_ROUTE}?limit=25`,
    ]);

    await page.reload();
    await settled(page);
    await expect(taskList(page)).toBeVisible();
    await section(page).getByText('Quadro', { exact: true }).click();
    await expect(column(page, 'A fazer').getByRole('listitem')).toHaveCount(2);
    expect(new URL(page.url()).searchParams.get('view')).toBe('board');
  });

  test('pages each column apart, and says when a column has more than it shows', async ({
    page,
  }) => {
    const many = Array.from({ length: 12 }, (_, index) => ({
      ...tasks()[PORTAL_ID][1],
      id: `e3000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
      title: `Tarefa ${index + 1}`,
    }));
    const workspace = await openAs(page, {
      view: 'board',
      state: { tasks: { [PORTAL_ID]: [...many, ...tasks()[PORTAL_ID].slice(2)] } },
    });

    await expect(board(page).getByRole('heading', { name: 'A fazer' })).toHaveText(
      'A fazer10+mais de 10 tarefas',
    );
    const before = workspace.requests.length;
    await page
      .getByRole('navigation', { name: 'Páginas: Tarefas: A fazer' })
      .getByRole('button', { name: 'Próxima' })
      .click();

    await expect(column(page, 'A fazer').getByRole('listitem')).toHaveCount(2);
    expect(workspace.requests.slice(before)).toHaveLength(1);
    // O número é sobre a coluna, e não sobre a página dela que está na tela.
    await expect(board(page).getByRole('heading', { name: 'A fazer' })).toHaveText(
      'A fazer10+mais de 10 tarefas',
    );
  });

  test('says of each column that it is empty, and of a project without tasks what to do', async ({
    page,
  }) => {
    await openAs(page, { projectId: CAMPAIGN_ID, view: 'board' });

    for (const text of [
      'Nada a fazer por aqui.',
      'Nenhuma tarefa em andamento.',
      'Nenhuma tarefa bloqueada.',
      'Nenhuma tarefa concluída.',
      'Nenhuma tarefa cancelada.',
    ]) {
      await expect(board(page).getByText(text)).toBeVisible();
    }
    await section(page).getByText('Lista', { exact: true }).click();
    await expect(
      section(page).getByRole('heading', { name: 'Nenhuma tarefa neste projeto' }),
    ).toBeVisible();
    await expect(section(page)).toContainText(
      'Crie a primeira tarefa e escolha quem vai cuidar dela.',
    );
    await expectAccessible(page);
  });

  test('shows who does each task by identifier, and says so, when the names cannot be read', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', '/collaborators', problem(503, 'platform.dependency_unavailable'));

    await page.goto(`/project?organization=${AURORA.id}&project=${PORTAL_ID}&view=list`);
    await settled(page);

    await expect(section(page).getByText('Os nomes não puderam ser carregados')).toBeVisible();
    await expect(task(page, REPORT)).toContainText(`Pessoa (final ${CARLA.identityId.slice(-4)})`);
    // O nome da própria pessoa vem da sessão.
    await expect(task(page, KICKOFF)).toContainText('Bruno Lima (você)');
  });

  test('keeps saying so while a card still has no name, whatever the other columns have', async ({
    page,
  }) => {
    const [, login, report] = tasks()[PORTAL_ID];
    await signedInWith(page);
    await simulateWorkspace(page, AURORA.id, {
      tasks: { [PORTAL_ID]: [login, { ...report, status: 'BLOCKED' }] },
    });
    await page.route('**/collaborators**', (route) =>
      route.fulfill(problem(503, 'platform.dependency_unavailable')),
    );
    await page.goto(`/project?organization=${AURORA.id}&project=${PORTAL_ID}&view=board`);
    await settled(page);
    const note = section(page).getByText('Os nomes não puderam ser carregados');
    await expect(note).toBeVisible();

    // As duas colunas que isto lê de novo não têm ninguém a nomear.
    await page.getByRole('button', { name: `Iniciar ${LOGIN}` }).click();
    await expect(column(page, 'Em andamento').getByRole('listitem')).toHaveCount(1);

    await expect(task(page, REPORT)).toContainText(`Pessoa (final ${CARLA.identityId.slice(-4)})`);
    await expect(note).toBeVisible();

    // As tarefas da própria pessoa: nada na tela está mais sem nome.
    await assigneeFilter(page).selectOption({ label: 'Minhas tarefas' });
    await expect(task(page, REPORT)).toHaveCount(0);
    await expect(note).toBeHidden();
  });

  test('stops saying so when the other view finds the names', async ({ page }) => {
    await signedInWith(page);
    await simulateWorkspace(page, AURORA.id);
    await page.route('**/collaborators**', (route) =>
      route.fulfill(problem(503, 'platform.dependency_unavailable')),
    );
    await page.goto(`/project?organization=${AURORA.id}&project=${PORTAL_ID}&view=board`);
    await settled(page);
    const note = section(page).getByText('Os nomes não puderam ser carregados');
    await expect(note).toBeVisible();
    await page.unroute('**/collaborators**');

    await section(page).getByText('Lista', { exact: true }).click();

    await expect(task(page, REPORT)).toContainText('Carla');
    await expect(note).toBeHidden();
  });

  test('keeps the rest of the page when the tasks cannot be read, and tries again', async ({
    page,
  }) => {
    await signedInWith(page);
    const workspace = await simulateWorkspace(page, AURORA.id);
    workspace.refuseNext('GET', TASKS_ROUTE, problem(503, 'platform.dependency_unavailable'));

    await page.goto(`/project?organization=${AURORA.id}&project=${PORTAL_ID}&view=list`);

    await expect(section(page).getByRole('alert')).toContainText('Código de suporte');
    await expect(
      page.getByRole('list', { name: 'Participantes do projeto' }).getByRole('listitem'),
    ).toHaveCount(3);
    await section(page).getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(taskList(page).getByRole('listitem')).toHaveCount(6);
    // O botão que foi pressionado se foi, e o foco continua onde estão as tarefas.
    await expect(section(page).locator('.nx-paged-list__region')).toBeFocused();
  });

  test('writes hostile titles, descriptions and names as text', async ({ page }) => {
    const hostile = '<img src=x onerror="document.title=1">';
    const [first] = tasks()[PORTAL_ID];
    await openAs(page, {
      view: 'list',
      state: {
        tasks: { [PORTAL_ID]: [{ ...first, title: hostile, description: hostile }] },
        collaborators: [{ ...BRUNO, displayName: hostile }],
      },
    });

    await openTask(page, hostile);

    await expect(dialog(page)).toHaveAccessibleName(hostile);
    await expect(dialog(page).locator('.nx-project__description-text')).toHaveText(hostile);
    await expect(page.locator('main img, .modal img')).toHaveCount(0);
  });

  // --------------------------------------------------------------------------------------- filtros

  test('filters by person and by state, keeps both in the address, and opens again on them', async ({
    page,
  }) => {
    const workspace = await openAs(page, { view: 'list' });
    // Todos do projeto, por nome; a própria pessoa é "Minhas tarefas".
    expect(await peopleOffered(assigneeFilter(page))).toEqual([
      'Todos os responsáveis',
      'Minhas tarefas',
      'Carla Mendes',
      'Davi Rocha',
    ]);
    const before = workspace.requests.length;

    await assigneeFilter(page).selectOption({ label: 'Minhas tarefas' });
    await expect(taskList(page).getByRole('listitem')).toHaveCount(2);
    expect(await titlesIn(taskList(page))).toEqual([KICKOFF, SURVEY]);

    await statusFilter(page).selectOption({ label: 'Concluída' });
    await expect(taskList(page).getByRole('listitem')).toHaveCount(1);
    expect(await titlesIn(taskList(page))).toEqual([SURVEY]);

    expect(workspace.requests.slice(before).map(({ resource }) => resource)).toEqual([
      `${TASKS_ROUTE}?assigneeId=${BRUNO.identityId}&limit=25`,
      `${TASKS_ROUTE}?status=DONE&assigneeId=${BRUNO.identityId}&limit=25`,
    ]);
    // "me", e não o identificador: o endereço pode ser enviado a um colega.
    const { searchParams } = new URL(page.url());
    expect(Object.fromEntries(searchParams)).toEqual({
      organization: AURORA.id,
      project: PORTAL_ID,
      view: 'list',
      status: 'DONE',
      assignee: 'me',
    });

    await page.reload();
    await settled(page);
    expect(await titlesIn(taskList(page))).toEqual([SURVEY]);
    await expect(assigneeFilter(page)).toHaveValue('me');
    await expect(statusFilter(page)).toHaveValue('DONE');
  });

  test('filters the board by person, where the columns are the filter by state', async ({
    page,
  }) => {
    await openAs(page, { view: 'board' });
    await expect(statusFilter(page)).toHaveCount(0);

    await assigneeFilter(page).selectOption({ label: 'Davi Rocha' });

    await expect(section(page).getByRole('listitem')).toHaveCount(1);
    expect(await titlesIn(column(page, 'Bloqueadas'))).toEqual([CONTRACT]);
    await expect(board(page).getByText('Nada a fazer por aqui.')).toBeVisible();
    expect(new URL(page.url()).searchParams.get('assignee')).toBe(DAVI.identityId);
  });

  test('says that the filters may be why nothing appears, and clears them', async ({ page }) => {
    await openAs(page, { view: 'list', search: `&status=DONE&assignee=${CARLA.identityId}` });

    await expect(
      section(page).getByRole('heading', { name: 'Nenhuma tarefa com estes filtros' }),
    ).toBeVisible();
    await expect(assigneeFilter(page)).toHaveValue(CARLA.identityId);
    await section(page).getByRole('button', { name: 'Limpar filtros' }).click();

    await expect(taskList(page).getByRole('listitem')).toHaveCount(6);
    await expect(assigneeFilter(page)).toHaveValue('');
    await expect(statusFilter(page)).toHaveValue('');
    // O botão que foi pressionado se foi: o foco vai para os filtros que ele limpou.
    await expect(assigneeFilter(page)).toBeFocused();
    expect(new URL(page.url()).searchParams.has('status')).toBe(false);
    expect(new URL(page.url()).searchParams.has('assignee')).toBe(false);
  });

  test('clears the filters on screen also where a click does not focus the button', async ({
    page,
  }) => {
    // O Safari não dá o foco a um botão que é clicado; um evento também não.
    await openAs(page, { view: 'list', search: `&status=DONE&assignee=${CARLA.identityId}` });

    await section(page).getByRole('button', { name: 'Limpar filtros' }).dispatchEvent('click');

    await expect(taskList(page).getByRole('listitem')).toHaveCount(6);
    await expect(statusFilter(page)).toHaveValue('');
    await expect(assigneeFilter(page)).toBeFocused();
  });

  test('takes an address with choices that do not exist for one without them', async ({ page }) => {
    const workspace = await openAs(page, {
      view: 'list',
      search: '&status=ARCHIVED&assignee=..%2F..%2Fmembers',
    });

    await expect(taskList(page).getByRole('listitem')).toHaveCount(6);
    expect(
      workspace.requests
        .map(({ resource }) => resource)
        .filter((resource) => resource.startsWith(TASKS_ROUTE)),
    ).toEqual([`${TASKS_ROUTE}?limit=25`]);
  });

  // -------------------------------------------------------------------------- o que cada papel faz

  for (const role of ['OWNER', 'ADMIN', 'MANAGER']) {
    test(`offers ${role} the creation, the edition and the next step of every task`, async ({
      page,
    }) => {
      await openAs(page, { role, view: 'board' });

      await expect(createButton(page)).toBeVisible();
      for (const name of [
        `Iniciar ${KICKOFF}`,
        `Iniciar ${LOGIN}`,
        `Concluir ${REPORT}`,
        `Retomar ${CONTRACT}`,
        `Reabrir ${SURVEY}`,
      ]) {
        await expect(section(page).getByRole('button', { name, exact: true })).toBeVisible();
      }
      // Nada sai de uma tarefa cancelada: o único botão é o que a abre.
      await expect(task(page, PROTOTYPE).getByRole('button')).toHaveCount(1);
      await openTask(page, LOGIN);
      await expect(dialog(page).getByRole('button', { name: 'Editar tarefa' })).toBeVisible();
    });
  }

  test('offers a membro only the state of the tasks assigned to them', async ({ page }) => {
    const workspace = await openAs(page, { role: 'MEMBER', view: 'board' });

    await expect(createButton(page)).toHaveCount(0);
    // O papel pelo nome que o resto do produto lhe dá.
    await expect(
      section(page).getByText(
        'Com o papel de membro, você muda a situação das tarefas atribuídas a você',
      ),
    ).toBeVisible();
    await expect(task(page, KICKOFF).getByRole('button', { name: /^Iniciar/ })).toBeVisible();
    await expect(task(page, SURVEY).getByRole('button', { name: /^Reabrir/ })).toBeVisible();
    for (const title of [LOGIN, REPORT, CONTRACT]) {
      await expect(task(page, title).getByRole('button')).toHaveCount(1);
    }

    await openTask(page, REPORT);
    await expect(movesOffered(page)).toHaveCount(0);
    await expect(dialog(page).getByRole('button', { name: 'Editar tarefa' })).toHaveCount(0);
    await page.keyboard.press('Escape');
    await expect(page.locator('.modal')).toHaveCount(0);

    await openTask(page, KICKOFF);
    await expect(movesOffered(page)).toHaveText(['Iniciar', 'Cancelar tarefa']);
    await expect(dialog(page).getByRole('button', { name: 'Editar tarefa' })).toHaveCount(0);
    await movesOffered(page).first().click();
    await expect(toast(page, 'Tarefa iniciada')).toContainText(KICKOFF);
    expect(workspace.changes().map(({ body }) => body)).toEqual([{ status: 'IN_PROGRESS' }]);
    // A lista de membros, com os papéis, seria recusada a este papel.
    expect(workspace.requests.map(({ resource }) => resource)).not.toContainEqual(
      expect.stringMatching(/^\/members/),
    );
  });

  test('offers a leitor nothing, not even on a task of their own, and says why', async ({
    page,
  }) => {
    const workspace = await openAs(page, { role: 'VIEWER', view: 'board' });

    await expect(createButton(page)).toHaveCount(0);
    await expect(section(page).getByText('você acompanha as tarefas sem alterá-las')).toBeVisible();
    // Só os títulos, que abrem as tarefas.
    await expect(section(page).getByRole('listitem').getByRole('button')).toHaveCount(6);
    await openTask(page, KICKOFF);
    await expect(dialog(page).locator('.modal-body').getByRole('button')).toHaveCount(0);
    expect(workspace.requests.map(({ resource }) => resource)).not.toContainEqual(
      expect.stringMatching(/^\/(collaborators|members)/),
    );
    await expectAccessible(page);
  });

  test('shows the tasks of an archived project and offers no change', async ({ page }) => {
    const workspace = await openAs(page, { projectId: ARCHIVE_ID, view: 'list' });

    await expect(createButton(page)).toBeHidden();
    await expect(taskList(page).getByRole('listitem').getByRole('button')).toHaveText([
      'Desligar o servidor antigo',
    ]);
    await openTask(page, 'Desligar o servidor antigo');
    await expect(dialog(page).locator('.modal-body').getByRole('button')).toHaveCount(0);
    expect(workspace.changes()).toEqual([]);
  });

  test('says nothing about what a role changes where nothing can be changed', async ({ page }) => {
    await openAs(page, { role: 'MEMBER', projectId: ARCHIVE_ID, view: 'list' });

    await expect(
      section(page).getByText('você muda a situação das tarefas atribuídas a você'),
    ).toBeHidden();
  });

  // ------------------------------------------------------------------------------------ uma tarefa

  test.describe('the dialog of a task', () => {
    test('shows everything about the task, read again when it opens', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      const before = workspace.requests.length;

      await openTask(page, KICKOFF);

      await expect(dialog(page)).toHaveAccessibleName(KICKOFF);
      await expect(dialog(page).locator('dt')).toHaveText([
        'Situação',
        'Responsável',
        'Prazo',
        'Criada em',
        'Atualizada em',
      ]);
      await expect(dialog(page).locator('dd').nth(0)).toHaveText('A fazerAtrasada');
      await expect(dialog(page).locator('dd').nth(1)).toHaveText('Bruno Lima (você)');
      await expect(dialog(page).locator('dd').nth(2)).toHaveText('10 de mar. de 2020');
      await expect(dialog(page).locator('dd').nth(3)).toContainText('por Ana Souza');
      // As quebras de linha com que foi digitada são mantidas.
      await expect(dialog(page).locator('.nx-project__description-text')).toHaveText(
        'Reunir os objetivos do cliente.\nLevar o cronograma.',
        { useInnerText: true },
      );
      expect(workspace.requests.slice(before).map(({ resource }) => resource)).toEqual([
        routeOf(KICKOFF_ID),
      ]);
      await expectAccessible(page);
    });

    test('says what the task does not have', async ({ page }) => {
      await openAs(page, { view: 'list' });

      await openTask(page, LOGIN);

      await expect(dialog(page).locator('dd').nth(1)).toHaveText('Sem responsável');
      await expect(dialog(page).locator('dd').nth(2)).toHaveText('Sem prazo');
      await expect(dialog(page)).toContainText('Esta tarefa não tem descrição.');
    });

    for (const [title, moves] of [
      [KICKOFF, ['Iniciar', 'Cancelar tarefa']],
      [REPORT, ['Concluir', 'Bloquear', 'Voltar para A fazer', 'Cancelar tarefa']],
      [CONTRACT, ['Retomar', 'Concluir', 'Cancelar tarefa']],
      [SURVEY, ['Reabrir']],
    ]) {
      test(`offers "${title}" the changes of its state and no other`, async ({ page }) => {
        await openAs(page, { view: 'list' });
        await openTask(page, title);
        await expect(movesOffered(page)).toHaveText(moves);
      });
    }

    test('offers no change of state to a canceled task, which can still be corrected', async ({
      page,
    }) => {
      await openAs(page, { view: 'list' });
      await openTask(page, PROTOTYPE);
      await expect(movesOffered(page)).toHaveCount(0);
      await expect(dialog(page).getByRole('button', { name: 'Editar tarefa' })).toBeVisible();
    });

    /** O primeiro botão muda a tarefa: um segundo Enter no título o pressionaria. */
    test('takes the focus without putting it on a button, and gives it back to the title', async ({
      page,
      isMobile,
    }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      const workspace = await openAs(page, { view: 'list' });
      const title = page.getByRole('button', { name: REPORT, exact: true });

      await title.focus();
      await page.keyboard.press('Enter');
      await expect(movesOffered(page)).toHaveCount(4);
      await expect(dialog(page)).toBeFocused();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Escape');

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(title).toBeFocused();
      expect(workspace.changes()).toEqual([]);
    });

    test('says that the task is not there', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.refuseNext('GET', routeOf(REPORT_ID), problem(404, 'task.not_found'));
      await page.getByRole('button', { name: REPORT, exact: true }).click();
      await expect(dialog(page).getByRole('alert')).toContainText('Não encontramos esta tarefa');
      // Pedir de novo teria a mesma resposta: isso não é oferecido.
      await expect(dialog(page).getByRole('button', { name: 'Tentar novamente' })).toHaveCount(0);
      await expectAccessible(page);
    });

    test('says that the task could not be read, and reads it again when asked', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.refuseNext(
        'GET',
        routeOf(REPORT_ID),
        problem(503, 'platform.dependency_unavailable'),
      );
      await page.getByRole('button', { name: REPORT, exact: true }).click();
      await expect(dialog(page).getByRole('alert')).toContainText('Código de suporte');
      const slow = workspace.hold('GET', routeOf(REPORT_ID));

      await dialog(page).getByRole('button', { name: 'Tentar novamente' }).click();
      // O botão que foi pressionado se foi, e o teclado continua no diálogo.
      await expect(dialog(page).getByText('Carregando a tarefa')).toBeAttached();
      await expect(dialog(page)).toBeFocused();
      slow.release();
      await expect(movesOffered(page)).toHaveCount(4);
    });

    test('can be left while the task is still being read', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      const slow = workspace.hold('GET', routeOf(REPORT_ID));

      await page.getByRole('button', { name: REPORT, exact: true }).click();
      await expect(dialog(page).getByText('Carregando a tarefa')).toBeAttached();
      await expect(dialog(page)).toBeFocused();
      await page.keyboard.press('Escape');
      await expect(page.locator('.modal')).toHaveCount(0);
      slow.release();

      // A resposta atrasada não abre nada.
      await openTask(page, LOGIN);
      await expect(dialog(page)).toHaveAccessibleName(LOGIN);
    });

    test('leaves the page with the reason when the organization was suspended meanwhile', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.refuseNext('GET', routeOf(REPORT_ID), problem(403, 'tenant.suspended'));

      await page.getByRole('button', { name: REPORT, exact: true }).click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.modal')).toHaveCount(0);
    });
  });

  // -------------------------------------------------------------------------- mudanças de situação

  test.describe('changing the state', () => {
    test('finishes a task in one click on the board, and reads only the two columns', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page, { view: 'board' });
      const before = workspace.requests.length;
      const version = workspace.taskTagOf(PORTAL_ID, REPORT_ID);

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(toast(page, 'Tarefa concluída')).toContainText(REPORT);
      await expect(column(page, 'Concluídas').getByRole('listitem')).toHaveCount(2);
      await expect(board(page).getByText('Nenhuma tarefa em andamento.')).toBeVisible();
      // O cartão chega à coluna nova com um destaque, e só ele: é o que mostra aonde a tarefa foi.
      await expect(task(page, REPORT)).toHaveClass(/nx-task--arrived nx-task--completed/);
      await expect(page.locator('.nx-task--arrived')).toHaveCount(1);
      expect(
        workspace.requests.slice(before).map(({ method, resource, ifMatch, csrf, body }) => ({
          method,
          resource,
          ifMatch,
          csrf,
          body,
        })),
      ).toEqual([
        {
          method: 'GET',
          resource: routeOf(REPORT_ID),
          ifMatch: null,
          csrf: null,
          body: null,
        },
        {
          method: 'PATCH',
          resource: routeOf(REPORT_ID),
          ifMatch: version,
          csrf: CSRF_TOKEN,
          body: { status: 'DONE' },
        },
        ...['IN_PROGRESS', 'DONE'].map((status) => ({
          method: 'GET',
          resource: `${TASKS_ROUTE}?status=${status}&limit=10`,
          ifMatch: null,
          csrf: null,
          body: null,
        })),
      ]);
      console.expectClean();
    });

    test('highlights each card that arrives when two tasks change one right after the other', async ({
      page,
    }) => {
      await openAs(page, { view: 'board' });
      // A coluna das concluídas demora: a segunda mudança termina antes de a primeira ser desenhada.
      const finished = Promise.withResolvers();
      await page.route(`**${TASKS_ROUTE}?status=DONE*`, async (route) => {
        await finished.promise;
        await route.fallback();
      });

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();
      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      await page.getByRole('button', { name: `Iniciar ${LOGIN}` }).click();
      await expect(task(page, LOGIN)).toHaveClass(/nx-task--arrived/);
      await expect(column(page, 'A fazer').getByRole('listitem')).toHaveCount(1);
      await expect(task(page, REPORT)).toHaveCount(0);
      finished.resolve();

      await expect(task(page, REPORT)).toHaveClass(/nx-task--arrived nx-task--completed/);
    });

    test('goes through the whole life of a task on the list, with buttons alone', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });

      await task(page, LOGIN)
        .getByRole('button', { name: /^Iniciar/ })
        .click();
      await expect(task(page, LOGIN).getByText('Em andamento')).toBeVisible();
      await openTask(page, LOGIN);
      await movesOffered(page).filter({ hasText: 'Bloquear' }).click();
      await expect(task(page, LOGIN).getByText('Bloqueada')).toBeVisible();
      await task(page, LOGIN)
        .getByRole('button', { name: /^Retomar/ })
        .click();
      await expect(task(page, LOGIN).getByText('Em andamento')).toBeVisible();
      await task(page, LOGIN)
        .getByRole('button', { name: /^Concluir/ })
        .click();
      await expect(task(page, LOGIN).getByText('Concluída')).toBeVisible();
      await task(page, LOGIN)
        .getByRole('button', { name: /^Reabrir/ })
        .click();
      await expect(task(page, LOGIN).getByText('Em andamento')).toBeVisible();

      expect(workspace.changes().map(({ body }) => body.status)).toEqual([
        'IN_PROGRESS',
        'BLOCKED',
        'IN_PROGRESS',
        'DONE',
        'IN_PROGRESS',
      ]);
    });

    test('keeps the focus in the column when the card that had it leaves', async ({
      page,
      isMobile,
    }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      await openAs(page, { view: 'board' });

      await page.getByRole('button', { name: `Iniciar ${LOGIN}` }).focus();
      await page.keyboard.press('Enter');

      await expect(column(page, 'Em andamento').getByRole('listitem')).toHaveCount(2);
      await expect(column(page, 'A fazer')).toBeFocused();
    });

    test('is asked for once, however many times the button is pressed', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });
      const slow = workspace.hold('PATCH', routeOf(REPORT_ID));
      const button = page.getByRole('button', { name: `Concluir ${REPORT}` });

      await button.click();
      await expect(button).toHaveAttribute('aria-busy', 'true');
      await button.click({ force: true });
      await button.click({ force: true });
      slow.release();

      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      expect(changesOf(workspace)).toEqual([`PATCH ${routeOf(REPORT_ID)}`]);
    });

    test('is asked for once also after the answer, until the card is drawn again', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });
      const slow = workspace.hold('GET', TASKS_ROUTE);
      const button = page.getByRole('button', { name: `Concluir ${REPORT}` });

      await button.click();
      // A mudança foi feita e a coluna do cartão ainda está sendo lida.
      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      await expect(button).toHaveAttribute('aria-busy', 'true');
      await expect(button).toBeFocused();
      await page.keyboard.press('Enter');
      await button.click({ force: true });
      slow.release();

      await expect(column(page, 'Em andamento').getByRole('listitem')).toHaveCount(0);
      await expect(page.locator('.toast')).toHaveCount(1);
      expect(changesOf(workspace)).toEqual([`PATCH ${routeOf(REPORT_ID)}`]);
    });

    test('is not announced by the page itself: the notice already says it', async ({ page }) => {
      await openAs(page, { view: 'board' });

      await expect(page.locator('#project-content')).toHaveAttribute('aria-live', 'polite');
      await expect(section(page)).toHaveAttribute('aria-live', 'off');
    });

    test('leaves no number beside a column that could not be read again', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });
      const title = board(page).getByRole('heading', { name: /^Em andamento/ });
      await expect(title).toContainText('1 tarefa');
      workspace.refuseNext('GET', TASKS_ROUTE, problem(503, 'platform.dependency_unavailable'));

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(board(page).getByRole('alert')).toBeVisible();
      await expect(title).toHaveText('Em andamento');
    });

    test('asks before a cancellation, which has no way back, inside the same dialog', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openTask(page, CONTRACT);
      await movesOffered(page).filter({ hasText: 'Cancelar tarefa' }).click();

      await expect(dialog(page)).toHaveCount(1);
      await expect(dialog(page)).toHaveAccessibleName(`Cancelar a tarefa ${CONTRACT}?`);
      await expect(dialog(page)).toContainText('não pode ser retomada');
      const back = dialog(page).getByRole('button', { name: 'Voltar' });
      await expect(back).toBeFocused();
      await expectAccessible(page);
      await back.click();
      // De volta à tarefa, sem nada pedido.
      await expect(dialog(page)).toHaveAccessibleName(CONTRACT);
      expect(workspace.changes()).toEqual([]);

      await movesOffered(page).filter({ hasText: 'Cancelar tarefa' }).click();
      await pressToClose(dialog(page), 'Cancelar tarefa');

      await expect(toast(page, 'Tarefa cancelada')).toContainText(CONTRACT);
      await expect(task(page, CONTRACT).getByText('Cancelada')).toBeVisible();
      await expect(task(page, CONTRACT).getByRole('button')).toHaveCount(1);
      expect(workspace.changes().map(({ body }) => body)).toEqual([{ status: 'CANCELED' }]);
    });

    test('cannot be left while the change is on its way', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openTask(page, REPORT);
      const slow = workspace.hold('PATCH', routeOf(REPORT_ID));

      await movesOffered(page).filter({ hasText: 'Concluir' }).click();
      await expect(movesOffered(page).filter({ hasText: 'Bloquear' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Editar tarefa' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toHaveCount(0);
      await page.keyboard.press('Escape');
      // Um diálogo que está saindo continua visível por um instante, mas perde esta classe na hora.
      await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
      slow.release();

      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.changes()).toHaveLength(1);
    });

    test('says that a reopened task needs another assignee when the one it has became a leitor', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      const survey = workspace.task(PORTAL_ID, SURVEY_ID);
      survey.assigneeId = CARLA.identityId;
      workspace.members.find(({ identityId }) => identityId === CARLA.identityId).role = 'VIEWER';

      await task(page, SURVEY)
        .getByRole('button', { name: /^Reabrir/ })
        .click();

      await expect(
        toast(page, 'O responsável não pode receber esta tarefa de volta'),
      ).toContainText('antes de reabrir, a tarefa precisa de outro responsável, ou de nenhum');
      expect(survey.status).toBe('DONE');
      // Uma recusa fica até ser dispensada, e em um celular ela está sobre a lista.
      await toast(page, 'O responsável').getByRole('button', { name: 'Fechar' }).click();

      // A saída para onde o texto aponta funciona: ninguém a faz, e ela pode ser reaberta.
      await openEdition(page, SURVEY);
      await assigneeSelect(page).selectOption({ label: 'Sem responsável' });
      await save(page);
      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      await task(page, SURVEY)
        .getByRole('button', { name: /^Reabrir/ })
        .click();
      await expect(toast(page, 'Tarefa reaberta')).toBeVisible();
    });

    test('says that the role no longer allows it, and reads the whole page again', async ({
      page,
    }) => {
      const workspace = await openAs(page, { role: 'MANAGER', view: 'list' });
      workspace.refuseNext(
        'PATCH',
        routeOf(REPORT_ID),
        problem(403, 'authorization.permission_denied'),
      );
      const before = workspace.requests.length;

      await task(page, REPORT)
        .getByRole('button', { name: /^Concluir/ })
        .click();

      await expect(toast(page, 'Seu papel não permite esta alteração')).toBeVisible();
      await expect
        .poll(() => workspace.requests.slice(before).map(({ resource }) => resource))
        .toContain(`/projects/${PORTAL_ID}`);
      await settled(page);
      await expect(task(page, REPORT).getByText('Em andamento')).toBeVisible();
    });

    test('reads the whole page after a refusal in the dialog, once it closes', async ({ page }) => {
      const workspace = await openAs(page, { role: 'MANAGER', view: 'list' });
      await openTask(page, REPORT);
      workspace.refuseNext(
        'PATCH',
        routeOf(REPORT_ID),
        problem(403, 'authorization.permission_denied'),
      );

      await movesOffered(page).filter({ hasText: 'Concluir' }).click();
      await expect(dialog(page).getByRole('alert')).toContainText(
        'Seu papel não permite esta alteração',
      );
      expect(workspace.requests.at(-1).method).toBe('PATCH');
      const before = workspace.requests.length;
      await page.keyboard.press('Escape');

      await expect
        .poll(() => workspace.requests.slice(before).map(({ resource }) => resource))
        .toContain(`/projects/${PORTAL_ID}`);
    });

    test('shows the project as archived when that is why the change was refused', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openTask(page, REPORT);
      workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
      await slowDialogs(page);

      await movesOffered(page).filter({ hasText: 'Concluir' }).click();
      await expect(page.locator('.modal')).not.toHaveClass(/\bshow\b/);
      // A página não é lida embaixo do diálogo: a mudança ainda é a última coisa pedida.
      await expect(page.locator('.modal')).toHaveCount(1);
      expect(workspace.requests.at(-1).method).toBe('PATCH');

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(toast(page, 'Este projeto está arquivado')).toBeVisible();
      await expect(page.locator('.nx-project__facts')).toContainText('Arquivado');
      await expect(createButton(page)).toBeHidden();
      await expect(task(page, REPORT).getByRole('button')).toHaveCount(1);
    });

    test('asks to sign in again when the session ended, and changes nothing by itself', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.refuseNext('PATCH', routeOf(REPORT_ID), sessionExpired());

      await task(page, REPORT)
        .getByRole('button', { name: /^Concluir/ })
        .click();

      await expect(dialog(page)).toHaveAccessibleName('Sua sessão terminou');
      expect(workspace.changes()).toHaveLength(1);
    });
  });

  // -------------------------------------------------- outra pessoa mudou a tarefa nesse meio tempo

  test.describe('when somebody else moved the task first', () => {
    test('changes nothing from the card, says what the state is now, and shows it', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });
      workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { status: 'BLOCKED' });

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(toast(page, 'A tarefa mudou antes do seu pedido')).toContainText(
        'A situação agora é “Bloqueada”, e o que você pediu não foi aplicado.',
      );
      await expect(column(page, 'Bloqueadas').getByRole('listitem')).toHaveCount(2);
      expect(workspace.changes()).toEqual([]);
      expect(workspace.task(PORTAL_ID, REPORT_ID).status).toBe('BLOCKED');
    });

    test('says that there is nothing left to do when the other person did the same', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });
      workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { status: 'DONE' });

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(toast(page, 'Não havia nada a mudar')).toContainText(
        'A situação da tarefa já é “Concluída”.',
      );
      await expect(column(page, 'Concluídas').getByRole('listitem')).toHaveCount(2);
      expect(workspace.changes()).toEqual([]);
    });

    test('blames nobody for a change of this person whose answer never arrived', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openTask(page, REPORT);
      await page.route(`**${routeOf(REPORT_ID)}`, async (route) => {
        if (route.request().method() !== 'PATCH') {
          return route.fallback();
        }
        await page.unroute(`**${routeOf(REPORT_ID)}`);
        workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { status: 'DONE' });
        return route.abort('connectionreset');
      });

      // A consulta que diria que a tarefa já está concluída também se perde.
      workspace.loseNext('GET', routeOf(REPORT_ID), { applied: false });
      await movesOffered(page).filter({ hasText: 'Concluir' }).click();
      await expect(dialog(page).getByRole('alert')).toContainText(
        'Não foi possível confirmar o resultado da operação',
      );
      await movesOffered(page).filter({ hasText: 'Concluir' }).click();

      await expect(dialog(page).getByRole('status')).toContainText('Não havia nada a mudar');
      await expect(dialog(page)).not.toContainText('Outra pessoa');
      await expect(movesOffered(page)).toHaveText(['Reabrir']);
    });

    test('brings the page up to what the dialog found, when it closes', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });
      workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { status: 'BLOCKED' });

      await openTask(page, REPORT);
      await expect(dialog(page)).toContainText('Bloqueada');
      const before = workspace.requests.length;
      await page.keyboard.press('Escape');

      await expect(column(page, 'Bloqueadas').getByRole('listitem')).toHaveCount(2);
      await expect(column(page, 'Em andamento').getByRole('listitem')).toHaveCount(0);
      // As tarefas e nada mais: uma leitura por coluna.
      expect(
        workspace.requests.slice(before).map(({ resource }) => resource.split('?')[0]),
      ).toEqual(COLUMNS.map(() => TASKS_ROUTE));
    });

    test('reads nothing again when the dialog found the task as the page shows it', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });

      await openTask(page, REPORT);
      const before = workspace.requests.length;
      await page.keyboard.press('Escape');
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('button', { name: REPORT, exact: true })).toBeFocused();

      expect(workspace.requests).toHaveLength(before);
    });

    test('shows the support code when the version in force cannot be read', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openTask(page, REPORT);
      workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { title: 'Montar o relatório final' });
      workspace.refuseNext('GET', routeOf(REPORT_ID), problem(500, 'platform.internal_error'));

      await movesOffered(page).filter({ hasText: 'Concluir' }).click();

      await expect(dialog(page).getByRole('alert')).toContainText(/Código de suporte: \S+/);
    });

    test('moves a card whose text changed, because a change of state overwrites no text', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });
      workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, { title: 'Montar o relatório final' });

      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();

      await expect(column(page, 'Concluídas')).toContainText('Montar o relatório final');
      // O aviso nomeia a tarefa como o quadro agora a nomeia.
      await expect(toast(page, 'Tarefa concluída')).toContainText('Montar o relatório final');
      expect(workspace.task(PORTAL_ID, REPORT_ID)).toMatchObject({
        status: 'DONE',
        title: 'Montar o relatório final',
      });
    });

    for (const [name, change, sentence] of [
      [
        'a version that is no longer the one shown',
        { title: 'Montar o relatório final' },
        'A versão atual não é mais a que você viu. A situação continua a mesma',
      ],
      [
        'a change the state it has now does not allow',
        { status: 'DONE' },
        'A situação agora é “Concluída”, e o que você pediu não foi aplicado.',
      ],
    ]) {
      test(`shows in the dialog the task as it is now after ${name}, and never insists`, async ({
        page,
      }) => {
        const workspace = await openAs(page, { view: 'list' });
        await openTask(page, REPORT);
        workspace.taskChangedElsewhere(PORTAL_ID, REPORT_ID, change);

        await movesOffered(page).filter({ hasText: 'Bloquear' }).click();

        await expect(dialog(page).getByRole('alert')).toContainText(
          'A tarefa mudou antes do seu pedido',
        );
        await expect(dialog(page).getByRole('alert')).toContainText(sentence);
        if (change.title) {
          await expect(dialog(page)).toHaveAccessibleName(change.title);
        } else {
          await expect(movesOffered(page)).toHaveText(['Reabrir']);
        }
        expect(changesOf(workspace)).toEqual([`PATCH ${routeOf(REPORT_ID)}`]);
        await expectAccessible(page);

        // A página atrás é lida de novo quando o diálogo fecha, e só então.
        const before = workspace.requests.length;
        await page.keyboard.press('Escape');
        await expect(page.locator('.modal')).toHaveCount(0);
        await expect.poll(() => workspace.requests.length).toBeGreaterThan(before);
        await expect(
          change.title
            ? page.getByRole('button', { name: change.title, exact: true })
            : task(page, REPORT).getByText('Concluída'),
        ).toBeVisible();
      });
    }
  });

  // ----------------------------------------------------------------------------- arrastar e soltar

  test.describe('dragging a card', () => {
    test.skip(({ isMobile }) => isMobile, 'The browser drags with a mouse, not with a finger.');

    const columnBox = (page, name) =>
      board(page).getByRole('region', { name: new RegExp(`^${name}`) });

    test('to a column the life cycle allows makes the change the button makes', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });

      await task(page, REPORT).dragTo(columnBox(page, 'Bloqueadas'));

      await expect(toast(page, 'Tarefa bloqueada')).toContainText(REPORT);
      await expect(column(page, 'Bloqueadas').getByRole('listitem')).toHaveCount(2);
      expect(workspace.changes().map(({ body }) => body)).toEqual([{ status: 'BLOCKED' }]);
    });

    test('to any other column does nothing', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });

      await task(page, LOGIN).dragTo(columnBox(page, 'Concluídas'));
      await task(page, LOGIN).dragTo(columnBox(page, 'A fazer'));

      expect(await titlesIn(column(page, 'A fazer'))).toEqual([KICKOFF, LOGIN]);
      await expect(page.locator('.nx-task--dragged')).toHaveCount(0);
      await expect(page.locator('.nx-board__column--accepts')).toHaveCount(0);
      expect(workspace.changes()).toEqual([]);
    });

    test('marks the columns that take it while it is in the air', async ({ page }) => {
      await openAs(page, { view: 'board' });

      await task(page, LOGIN).hover();
      await page.mouse.down();
      await columnBox(page, 'Em andamento').hover();
      await columnBox(page, 'Em andamento').hover();

      await expect(
        page.locator('.nx-board__column--accepts h3 > .nx-board__mark + span'),
      ).toHaveText(['Em andamento', 'Canceladas']);
      await expect(page.locator('.nx-board__column--over h3 > .nx-board__mark + span')).toHaveText([
        'Em andamento',
      ]);
      await page.mouse.up();
      await expect(page.locator('.nx-board__column--accepts')).toHaveCount(0);
    });

    test('ends when the column of the card is read again while it is in the air', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'board' });
      const slow = workspace.hold('GET', TASKS_ROUTE);
      await page.getByRole('button', { name: `Iniciar ${KICKOFF}` }).click();
      await expect(toast(page, 'Tarefa iniciada')).toBeVisible();

      await task(page, LOGIN).hover();
      await page.mouse.down();
      await columnBox(page, 'Canceladas').hover();
      await columnBox(page, 'Canceladas').hover();
      await expect(page.locator('.nx-board__column--accepts')).toHaveCount(2);
      slow.release();

      await expect(column(page, 'A fazer').getByRole('listitem')).toHaveCount(1);
      await expect(page.locator('.nx-board__column--accepts')).toHaveCount(0);
      await page.mouse.up();
      await expect(dialog(page)).toHaveCount(0);
      expect(workspace.changes()).toHaveLength(1);
    });

    test('of a task that is already being changed asks for nothing else', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });
      const slow = workspace.hold('PATCH', routeOf(REPORT_ID));
      await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();
      await expect.poll(() => workspace.changes().length).toBe(1);

      // Pelo canto: pressionar o botão, agora desabilitado, não iniciaria arrasto nenhum.
      await task(page, REPORT).dragTo(columnBox(page, 'Canceladas'), {
        sourcePosition: { x: 6, y: 6 },
      });

      // Nem mesmo a pergunta que um cancelamento faz antes.
      await expect(page.locator('.modal')).toHaveCount(0);
      slow.release();
      await expect(toast(page, 'Tarefa concluída')).toBeVisible();
      expect(workspace.changes()).toHaveLength(1);
    });

    test('to the canceled ones asks first', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });

      await task(page, LOGIN).dragTo(columnBox(page, 'Canceladas'));

      await expect(dialog(page)).toHaveAccessibleName(`Cancelar a tarefa ${LOGIN}?`);
      await pressToClose(dialog(page), 'Voltar');
      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.changes()).toEqual([]);
    });

    test('is offered only for the tasks the person may change', async ({ page }) => {
      await openAs(page, { role: 'MEMBER', view: 'board' });

      await expect(task(page, KICKOFF)).toHaveAttribute('draggable', 'true');
      for (const title of [LOGIN, REPORT, CONTRACT, PROTOTYPE]) {
        await expect(task(page, title)).not.toHaveAttribute('draggable', 'true');
      }
    });
  });

  // --------------------------------------------------------------------------------------- criação

  test.describe('creating a task', () => {
    test('sends what was filled, once, and shows the new task', async ({ page }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page, { view: 'list' });

      await createButton(page).click();
      await expect(dialog(page)).toHaveAccessibleName('Nova tarefa');
      await expect(titleField(page)).toBeFocused();
      await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
      // Quem participa do projeto, sem os leitores.
      expect(await peopleOffered(assigneeSelect(page))).toEqual([
        'Sem responsável',
        'Bruno Lima (você)',
        'Carla Mendes',
        'Davi Rocha',
      ]);
      await expectAccessible(page);
      await titleField(page).fill('  Publicar   o manual ');
      await descriptionField(page).fill('Versão em português.');
      await assigneeSelect(page).selectOption({ label: 'Davi Rocha' });
      await dueDateField(page).fill('2099-12-01');
      const before = workspace.requests.length;
      await submitCreation(page);

      await expect(toast(page, 'Tarefa criada')).toContainText('Publicar o manual');
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(task(page, 'Publicar o manual')).toContainText('Davi Rocha');
      await expect(task(page, 'Publicar o manual')).toContainText('1 de dez. de 2099');
      await expect(task(page, 'Publicar o manual').getByText('A fazer')).toBeVisible();
      expect(workspace.changes()).toEqual([
        {
          method: 'POST',
          resource: TASKS_ROUTE,
          body: {
            title: 'Publicar o manual',
            description: 'Versão em português.',
            assigneeId: DAVI.identityId,
            dueDate: '2099-12-01',
          },
          csrf: CSRF_TOKEN,
          ifMatch: null,
        },
      ]);
      // A criação e uma leitura da lista: o projeto não mudou.
      expect(workspace.requests.slice(before)).toHaveLength(2);
      await expect(createButton(page)).toBeFocused();
      console.expectClean();
    });

    test('creates one task when the button is pressed again while the dialog closes', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await createButton(page).click();
      await expect(titleField(page)).toBeFocused();
      await titleField(page).fill('Publicar o manual');
      await slowDialogs(page);
      const submit = await middleOf(dialog(page).getByRole('button', { name: 'Criar tarefa' }));

      await submitCreation(page);
      await expect(toast(page, 'Tarefa criada')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(1);
      await pressAgain(page, submit);

      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(task(page, 'Publicar o manual')).toHaveCount(1);
      expect(changesOf(workspace)).toEqual([`POST ${TASKS_ROUTE}`]);
    });

    test('creates one task when the answer arrives before the dialog finished opening', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await slowDialogs(page);
      await createButton(page).click();
      await titleField(page).fill('Publicar o manual');
      await titleField(page).press('Enter');
      await expect(toast(page, 'Tarefa criada')).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(1);

      await titleField(page).press('Enter');

      await expect(page.locator('.modal')).toHaveCount(0);
      expect(changesOf(workspace)).toEqual([`POST ${TASKS_ROUTE}`]);
    });

    test('creates nothing from a dialog that was left and is still closing', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      await createButton(page).click();
      await expect(titleField(page)).toBeFocused();
      await titleField(page).fill('Publicar o manual');
      await slowDialogs(page);
      const submit = await middleOf(dialog(page).getByRole('button', { name: 'Criar tarefa' }));

      await page.keyboard.press('Escape');
      await expect(page.locator('.modal')).not.toHaveClass(/\bshow\b/);
      await pressAgain(page, submit);

      await expect(page.locator('.modal')).toHaveCount(0);
      expect(workspace.changes()).toEqual([]);
    });

    test('needs only a title', async ({ page }) => {
      const workspace = await openAs(page, { view: 'board' });

      await createButton(page).click();
      await submitCreation(page);
      await expect(dialog(page)).toContainText('Informe o título da tarefa.');
      await expect(titleField(page)).toBeFocused();
      expect(workspace.changes()).toEqual([]);

      await titleField(page).fill('Publicar o manual');
      await submitCreation(page);
      await expect(column(page, 'A fazer').getByRole('listitem')).toHaveCount(3);
      expect(workspace.changes().map(({ body }) => body)).toEqual([{ title: 'Publicar o manual' }]);
    });

    test('says so when the new task is not among what the filters show', async ({ page }) => {
      await openAs(page, { view: 'list', search: '&assignee=me' });

      await createButton(page).click();
      await titleField(page).fill('Publicar o manual');
      await submitCreation(page);

      await expect(toast(page, 'Tarefa criada')).toContainText(
        'Publicar o manual. Ela não aparece com os filtros em uso.',
      );
      await expect(taskList(page).getByRole('listitem')).toHaveCount(2);
    });

    test('never offers a leitor of the project', async ({ page }) => {
      const people = participants();
      people[PORTAL_ID].push({
        identityId: ELISA.identityId,
        assignedAt: '2027-01-10T12:00:00Z',
      });
      await openAs(page, { view: 'list', state: { participants: people } });

      await createButton(page).click();
      await expect(dialog(page)).toContainText('O papel de leitor não recebe.');
      expect(await peopleOffered(assigneeSelect(page))).not.toContain('Elisa Prado');
    });

    test('can be created without an assignee when the people cannot be read', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.refuseNext('GET', '/members', problem(503, 'platform.dependency_unavailable'));

      await createButton(page).click();
      await expect(dialog(page)).toContainText(
        'Não foi possível carregar quem pode receber a tarefa.',
      );
      await titleField(page).fill('Publicar o manual');
      await submitCreation(page);

      await expect(toast(page, 'Tarefa criada')).toBeVisible();
      expect(workspace.task(PORTAL_ID, CREATED_TASK_ID).assigneeId).toBeNull();
    });

    for (const [code, status, field, message] of [
      ['task.assignee_not_eligible', 422, 'Responsável', 'papel de leitor, que não recebe tarefas'],
      ['task.assignee_not_participant', 422, 'Responsável', 'não participa mais deste projeto'],
      ['task.invalid_title', 400, 'Título', 'Use um título de 1 a 150 caracteres'],
      ['task.invalid_due_date', 400, 'Prazo (opcional)', 'Informe uma data do calendário'],
    ]) {
      test(`tells ${code} next to the field, and keeps what was typed`, async ({ page }) => {
        const workspace = await openAs(page, { view: 'list' });
        workspace.refuseNext('POST', TASKS_ROUTE, problem(status, code));

        await createButton(page).click();
        await titleField(page).fill('Publicar o manual');
        await submitCreation(page);

        const input = dialog(page).getByLabel(field);
        await expect(input).toHaveAttribute('aria-invalid', 'true');
        await expect(input).toHaveAccessibleDescription(new RegExp(message));
        await expect(titleField(page)).toHaveValue('Publicar o manual');
        expect(workspace.changes()).toHaveLength(1);
      });
    }

    test('says that a lost answer leaves a doubt, reads the list and sends nothing again', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await createButton(page).click();
      await titleField(page).fill('Publicar o manual');
      // A tarefa é criada e a resposta nunca chega.
      workspace.loseNext('POST', TASKS_ROUTE, { applied: true });

      await submitCreation(page);
      await expect(dialog(page).getByRole('alert')).toContainText(
        'Você já tem uma tarefa com este título',
      );
      await expect(titleField(page)).toHaveValue('Publicar o manual');
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(task(page, 'Publicar o manual')).toBeVisible();
      expect(workspace.changes()).toHaveLength(1);
    });

    test('says that the project was archived, and shows it read-only behind the dialog', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await createButton(page).click();
      await titleField(page).fill('Publicar o manual');
      workspace.changedElsewhere(PORTAL_ID, { status: 'ARCHIVED' });
      await submitCreation(page);

      await expect(dialog(page).getByRole('alert')).toContainText('A tarefa não foi criada.');
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect(page.locator('.nx-project__facts')).toContainText('Arquivado');
      await expect(createButton(page)).toBeHidden();
    });
  });

  // ---------------------------------------------------------------------------------------- edição

  test.describe('editing a task', () => {
    test('changes the assignee, the due date and the text, sending only what changed', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const workspace = await openAs(page, { view: 'list' });
      const version = workspace.taskTagOf(PORTAL_ID, KICKOFF_ID);

      await openEdition(page, KICKOFF);
      await expect(titleField(page)).toHaveValue(KICKOFF);
      await expect(titleField(page)).toBeFocused();
      await expect(assigneeSelect(page)).toHaveValue(BRUNO.identityId);
      await expect(dueDateField(page)).toHaveValue('2020-03-10');
      await expectAccessible(page);
      await assigneeSelect(page).selectOption({ label: 'Carla Mendes' });
      await dueDateField(page).fill('2099-01-15');
      const before = workspace.requests.length;
      await save(page);

      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      await expect(task(page, KICKOFF)).toContainText('Carla Mendes');
      await expect(task(page, KICKOFF)).toContainText('15 de jan. de 2099');
      await expect(task(page, KICKOFF).getByText('Atrasada')).toHaveCount(0);
      expect(workspace.changes().map(({ body, ifMatch }) => ({ body, ifMatch }))).toEqual([
        {
          body: { assigneeId: CARLA.identityId, dueDate: '2099-01-15' },
          ifMatch: version,
        },
      ]);
      // A mudança e uma leitura da lista. A versão editada é a que o diálogo tinha lido.
      expect(workspace.requests.slice(before)).toHaveLength(2);
      console.expectClean();
    });

    test('removes the assignee, the due date and the description', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });

      await openEdition(page, KICKOFF);
      await assigneeSelect(page).selectOption({ label: 'Sem responsável' });
      await dueDateField(page).fill('');
      await descriptionField(page).fill('');
      await save(page);

      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      await expect(task(page, KICKOFF)).toContainText('Sem responsável');
      expect(workspace.changes().map(({ body }) => body)).toEqual([
        { description: null, assigneeId: null, dueDate: null },
      ]);
      expect(workspace.task(PORTAL_ID, KICKOFF_ID)).toMatchObject({
        title: KICKOFF,
        description: null,
        assigneeId: null,
        dueDate: null,
      });
    });

    test('sends nothing when nothing was changed', async ({ page }) => {
      const workspace = await openAs(page, { view: 'list' });

      await openEdition(page, KICKOFF);
      await save(page);

      await expect(dialog(page).getByRole('alert')).toContainText('Nada foi alterado.');
      expect(workspace.changes()).toEqual([]);
    });

    /** Meia data é lida como um campo vazio: salvar apagaria o prazo que a tarefa tinha. */
    test('refuses half a date instead of taking it for no date', async ({ page, isMobile }) => {
      test.skip(isMobile, 'The date is typed with a keyboard in the desktop project.');
      const workspace = await openAs(page, { view: 'list' });
      await openEdition(page, LOGIN);

      await dueDateField(page).focus();
      await page.keyboard.type('03');
      await titleField(page).fill('Revisar a tela de acesso e a de saída');
      await save(page);

      await expect(dueDateField(page)).toHaveAccessibleDescription(/Complete a data/);
      expect(workspace.changes()).toEqual([]);
    });

    /** Senão salvar o título tiraria em silêncio a tarefa de quem a faz. */
    test('keeps an assignee who can no longer be chosen until the person changes it', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      workspace.members.find(({ identityId }) => identityId === CARLA.identityId).role = 'VIEWER';

      await openEdition(page, REPORT);
      expect(await peopleOffered(assigneeSelect(page))).toContain('Carla Mendes');
      await titleField(page).fill('Montar o relatório final');
      await save(page);

      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      expect(workspace.changes().map(({ body }) => body)).toEqual([
        { title: 'Montar o relatório final' },
      ]);
    });

    test('keeps what was typed when somebody else changed the same, and overwrites only knowingly', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openEdition(page, KICKOFF);
      await titleField(page).fill('Preparar a abertura');
      await dueDateField(page).fill('2099-01-15');
      await assigneeSelect(page).selectOption({ label: 'Davi Rocha' });
      workspace.taskChangedElsewhere(PORTAL_ID, KICKOFF_ID, {
        title: 'Preparar o encontro',
        dueDate: null,
        assigneeId: CARLA.identityId,
        description: 'Levar o contrato.',
        status: 'IN_PROGRESS',
      });
      await save(page);

      await expect(dialog(page).getByRole('alert')).toContainText(
        'A tarefa mudou enquanto você editava',
      );
      await expect(versionNotice(page).locator('dt')).toHaveText([
        'Título atual',
        'Responsável atual',
        'Prazo atual',
      ]);
      await expect(versionNotice(page).locator('dd')).toHaveText([
        'Preparar o encontro',
        'Carla Mendes',
        'Sem prazo',
      ]);
      await expect(versionNotice(page)).toContainText(
        'A situação da tarefa também mudou: agora é “Em andamento”.',
      );
      // O que foi digitado continua nos campos; o que não foi tocado está em dia.
      await expect(titleField(page)).toHaveValue('Preparar a abertura');
      await expect(dueDateField(page)).toHaveValue('2099-01-15');
      await expect(assigneeSelect(page)).toHaveValue(DAVI.identityId);
      await expect(descriptionField(page)).toHaveValue('Levar o contrato.');
      expect(workspace.task(PORTAL_ID, KICKOFF_ID).title).toBe('Preparar o encontro');
      expect(workspace.changes()).toHaveLength(1);
      await expectAccessible(page);

      const current = workspace.taskTagOf(PORTAL_ID, KICKOFF_ID);
      await save(page);

      await expect(toast(page, 'Tarefa atualizada')).toBeVisible();
      // Nem a situação nem a descrição da outra pessoa foram tocadas.
      expect(workspace.task(PORTAL_ID, KICKOFF_ID)).toMatchObject({
        title: 'Preparar a abertura',
        dueDate: '2099-01-15',
        assigneeId: DAVI.identityId,
        description: 'Levar o contrato.',
        status: 'IN_PROGRESS',
      });
      expect(workspace.changes().at(-1)).toMatchObject({ ifMatch: current });
    });

    test('gives up what was typed for the current version, when the person asks', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openEdition(page, KICKOFF);
      await assigneeSelect(page).selectOption({ label: 'Davi Rocha' });
      workspace.taskChangedElsewhere(PORTAL_ID, KICKOFF_ID, { assigneeId: CARLA.identityId });
      await save(page);
      await versionNotice(page).getByRole('button', { name: 'Usar a versão atual' }).click();

      await expect(assigneeSelect(page)).toHaveValue(CARLA.identityId);
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      // A página está tão antiga quanto a versão que foi recusada: ela é lida de novo.
      await expect(task(page, KICKOFF)).toContainText('Carla Mendes');
      expect(workspace.task(PORTAL_ID, KICKOFF_ID).assigneeId).toBe(CARLA.identityId);
      expect(workspace.changes()).toHaveLength(1);
    });

    test('tells next to the field that the person chosen became a leitor meanwhile', async ({
      page,
    }) => {
      const workspace = await openAs(page, { view: 'list' });
      await openEdition(page, LOGIN);
      await assigneeSelect(page).selectOption({ label: 'Davi Rocha' });
      workspace.members.find(({ identityId }) => identityId === DAVI.identityId).role = 'VIEWER';
      await save(page);

      await expect(assigneeSelect(page)).toHaveAccessibleDescription(
        /papel de leitor, que não recebe tarefas/,
      );
      expect(workspace.task(PORTAL_ID, LOGIN_ID).assigneeId).toBeNull();
    });
  });

  // ----------------------------------------------------------------------- a página em volta delas

  test('shows a task without its assignee once that person left the project', async ({ page }) => {
    await openAs(page, { view: 'board' });
    await expect(task(page, REPORT)).toContainText('Carla Mendes');

    await page.getByRole('button', { name: 'Remover Carla Mendes' }).click();
    await pressToClose(dialog(page), 'Remover do projeto');

    await expect(task(page, REPORT)).toContainText('Sem responsável');
    await expect(assigneeFilter(page).locator('option', { hasText: 'Carla Mendes' })).toHaveCount(
      0,
    );
  });

  test('gives every button of the section a name of its own', async ({ page }) => {
    for (const view of ['board', 'list']) {
      await openAs(page, { view });
      const names = await section(page)
        .getByRole('button')
        .evaluateAll((buttons) =>
          buttons.map((button) => button.getAttribute('aria-label') ?? button.textContent.trim()),
        );
      expect(names.length).toBeGreaterThan(10);
      expect(new Set(names).size).toBe(names.length);
    }
  });

  test('asks for nothing outside the organization of the address', async ({ page }) => {
    const asked = new Set();
    page.on('request', (request) => {
      const match = new URL(request.url()).pathname.match(/\/organizations\/([^/]+)/);
      if (match) {
        asked.add(match[1]);
      }
    });
    await openAs(page, { view: 'board' });
    await page.getByRole('button', { name: `Concluir ${REPORT}` }).click();
    await expect(toast(page, 'Tarefa concluída')).toBeVisible();

    expect([...asked]).toEqual([AURORA.id]);
  });

  test('never scrolls the page sideways, with a title longer than a column', async ({ page }) => {
    const long = 'Reestruturação-completa-do-atendimento-ao-cliente-corporativo-'.repeat(2);
    const state = {
      tasks: {
        [PORTAL_ID]: tasks()[PORTAL_ID].map((item, index) => ({
          ...item,
          title: `${long}${index}`,
          description: long,
        })),
      },
      collaborators: [BRUNO, ANA, CARLA, DAVI].map((person) => ({
        ...person,
        displayName: `${long}${person.displayName}`,
      })),
    };
    const overflow = () =>
      page.evaluate(
        () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
      );
    for (const view of ['board', 'list']) {
      await openAs(page, { view, state });
      expect(await overflow(), view).toBeLessThanOrEqual(0);
    }
    await openTask(page, `${long}0`);
    expect(
      await dialog(page).evaluate((modal) => modal.scrollWidth - modal.clientWidth),
    ).toBeLessThanOrEqual(0);
  });

  test('gives a finger at least 44 px on every control of the dialogs', async ({
    page,
    isMobile,
  }) => {
    test.skip(!isMobile, 'The size of a control is raised where the pointer is a finger.');
    await openAs(page, { view: 'list' });
    const small = () =>
      dialog(page).evaluate((modal) =>
        [...modal.querySelectorAll('button, input, select, textarea')]
          .map((control) => ({
            name: control.getAttribute('aria-label') ?? control.textContent.trim() ?? control.name,
            height: control.getBoundingClientRect().height,
          }))
          .filter(({ height }) => height < 43.5),
      );

    await openTask(page, REPORT);
    expect(await small()).toEqual([]);
    await dialog(page).getByRole('button', { name: 'Editar tarefa' }).click();
    await expect(titleField(page)).toBeFocused();
    expect(await small()).toEqual([]);
  });

  test('reaches every column with the keyboard where the board scrolls', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await page.setViewportSize({ width: 800, height: 900 });
    await openAs(page, { view: 'board' });
    const position = () => board(page).evaluate(({ scrollLeft }) => scrollLeft);
    expect(await position()).toBe(0);

    await board(page).focus();
    await page.keyboard.press('ArrowRight');
    await expect.poll(position).toBeGreaterThan(0);
  });
});
