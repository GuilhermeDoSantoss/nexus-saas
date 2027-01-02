/**
 * A visão geral de uma organização (`/overview?organization=<id>`): a organização nomeada no
 * endereço e nenhuma outra, o que cada papel vê do trabalho dela, o primeiro acesso, o que acontece
 * quando uma parte falha, e os estados em que nada da organização é mostrado. As respostas do
 * backend são simuladas (tests/e2e/support/overview.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  LUME,
  VERTICE,
  answerOrganizations,
  answerSession,
  problem,
  sessionExpired,
  signedIn,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import {
  USAGE,
  emptySummaryOf,
  latestEvents,
  simulateOverview,
  summaryOf,
} from '../support/overview.js';
import { simulatePeople } from '../support/people.js';
import { ARCHIVE_ID, PORTAL_ID, simulateWorkspace } from '../support/workspace.js';

/** O endereço da visão geral de uma organização. */
const overviewOf = ({ id }) => `/overview?organization=${id}`;

/** A organização dos testes, vista por alguém com outro papel. */
const as = (role) => ({ ...AURORA, role });

/**
 * As regiões da página, pelo nome que um leitor de tela dá a cada uma. Os números são nomeados pelo
 * que cobrem: a organização inteira, ou os projetos da pessoa.
 */
const numbersCard = (page) =>
  page.getByRole('region', { name: /^Números (da organização|dos seus projetos)$/ });
/**
 * O cartão depois que tem os números dele: a mesma região também diz que eles não puderam ser
 * lidos.
 */
const numbers = (page) => numbersCard(page).filter({ has: page.locator('.nx-stats') });
const progress = (page) => page.getByRole('region', { name: 'Andamento das tarefas' });
const firstSteps = (page) => page.getByRole('region', { name: 'Primeiros passos' });
const activity = (page) => page.getByRole('region', { name: 'Atividades recentes' });
const usage = (page) => page.getByRole('region', { name: 'Uso do plano' });

/**
 * Abre a visão geral com o backend simulado.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [organization] a organização, com o papel da pessoa
 * @param {object} [answers] o que substitui as respostas das leituras
 */
async function openOverview(page, organization = AURORA, answers = {}) {
  await signedInWith(page, { organizations: [organization, LUME, VERTICE] });
  const overview = await simulateOverview(page, organization, answers);
  await page.goto(overviewOf(organization));
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(organization.name);
  return overview;
}

/** O que cada número da página diz: o rótulo, o valor e o que ele cobre. */
const numbersShown = (page) =>
  numbers(page)
    .locator('.nx-stats__item')
    .evaluateAll((items) =>
      items.map((item) => [
        item.querySelector('dt').textContent,
        ...[...item.querySelectorAll('dd')].map((line) => line.textContent.trim()),
      ]),
    );

/** As requisições de uma página que nomeiam uma organização no caminho, por identificador. */
function organizationsAskedFor(page) {
  const asked = [];
  page.on('request', (request) => {
    const match = new URL(request.url()).pathname.match(/\/app\/api\/v1\/organizations\/([^/]+)/);
    if (match) {
      asked.push(match[1]);
    }
  });
  return asked;
}

test.describe('organization overview', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('shows whoever owns the organization all of its work, from one read of each part', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const overview = await openOverview(page);

    await expect(page).toHaveTitle(`${AURORA.name} · Nexus`);
    await expect(numbers(page)).toBeVisible();
    // Todo número da resposta simulada é diferente dos outros: um mostrado no lugar de outro
    // reprova aqui.
    expect(await numbersShown(page)).toEqual([
      ['Projetos ativos', '3', 'Mais 1 arquivado', 'Ver projetos'],
      ['Tarefas pendentes', '13', 'A fazer, em andamento ou bloqueadas'],
      ['Tarefas atrasadas', '6', 'Pendentes com o prazo vencido'],
      ['Membros ativos', '9', 'Na organização', 'Ver membros'],
    ]);
    await expect(progress(page)).toContainText('15 de 28 tarefas concluídas');
    await expect(progress(page).getByRole('listitem')).toHaveText([
      'Concluídas15',
      'Bloqueadas2',
      'Em andamento4',
      'A fazer7',
    ]);
    await expect(progress(page)).toContainText('Tarefas dos projetos ativos da organização.');
    await expect(progress(page)).toContainText('5 tarefas canceladas ficam fora desta conta.');
    await expect(usage(page)).toContainText('3 de 5');
    await expect(activity(page).getByRole('listitem')).toHaveCount(5);
    await expect(page.locator('#overview-content')).not.toHaveAttribute('aria-busy');
    await expect(
      page.getByRole('button', { name: `Organização atual: ${AURORA.name}` }),
    ).toBeVisible();

    // Uma leitura de cada parte, e os números do dia do calendário da própria pessoa.
    const day = await page.evaluate(() => {
      const now = new Date();
      const two = (value) => String(value).padStart(2, '0');
      return `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}`;
    });
    expect([...overview.requests].sort()).toEqual([
      'audit?limit=8',
      `summary?today=${day}`,
      'usage',
    ]);
    console.expectClean();
  });

  test('asks about the day of the person, not the one of another time zone', async ({
    browser,
    baseURL,
  }) => {
    // O mesmo instante já é dia 21 em Kiritimati e ainda é dia 19 em Pago Pago.
    for (const [timezoneId, day] of [
      ['Pacific/Kiritimati', '2027-01-21'],
      ['Pacific/Pago_Pago', '2027-01-19'],
    ]) {
      const context = await browser.newContext({ baseURL, timezoneId });
      await withCsrfCookie(context, baseURL);
      const page = await context.newPage();
      await page.clock.setFixedTime(new Date('2027-01-20T10:30:00Z'));
      const overview = await openOverview(page);
      await expect(numbers(page)).toBeVisible();

      expect(overview.requests).toContain(`summary?today=${day}`);
      await context.close();
    }
  });

  for (const { role, label, subtitle, title, tiles, covers, shortcuts, audited } of [
    {
      role: 'ADMIN',
      title: 'Números da organização',
      label: 'Administrador',
      subtitle: 'O andamento dos projetos e das tarefas desta organização.',
      tiles: [
        ['Projetos ativos', '3', 'Mais 1 arquivado', 'Ver projetos'],
        ['Tarefas pendentes', '13', 'A fazer, em andamento ou bloqueadas'],
        ['Tarefas atrasadas', '6', 'Pendentes com o prazo vencido'],
        ['Membros ativos', '9', 'Na organização', 'Ver membros'],
      ],
      covers: 'Tarefas dos projetos ativos da organização.',
      shortcuts: ['Convidar pessoa', 'Novo projeto'],
      audited: true,
    },
    {
      role: 'MANAGER',
      title: 'Números dos seus projetos',
      label: 'Gestor',
      subtitle: 'O andamento dos projetos de que você participa nesta organização.',
      tiles: [
        ['Projetos ativos', '3', 'De que você participa, mais 1 arquivado', 'Ver projetos'],
        ['Tarefas pendentes', '13', 'A fazer, em andamento ou bloqueadas'],
        ['Tarefas atrasadas', '6', 'Pendentes com o prazo vencido'],
        ['Membros ativos', '9', 'Na organização', 'Ver membros'],
      ],
      covers: 'Tarefas dos projetos ativos de que você participa.',
      shortcuts: ['Novo projeto'],
      audited: false,
    },
    {
      role: 'MEMBER',
      title: 'Números dos seus projetos',
      label: 'Membro',
      subtitle: 'O andamento dos projetos de que você participa nesta organização.',
      tiles: [
        ['Projetos ativos', '3', 'De que você participa, mais 1 arquivado', 'Ver projetos'],
        ['Tarefas pendentes', '13', 'A fazer, em andamento ou bloqueadas'],
        ['Tarefas atrasadas', '6', 'Pendentes com o prazo vencido'],
        // O número, e nenhum link: a lista de membros não é deste papel.
        ['Membros ativos', '9', 'Na organização'],
      ],
      covers: 'Tarefas dos projetos ativos de que você participa.',
      shortcuts: ['Ver seus projetos'],
      audited: false,
    },
    {
      role: 'VIEWER',
      title: 'Números dos seus projetos',
      label: 'Leitor',
      subtitle: 'O andamento dos projetos de que você participa nesta organização.',
      tiles: [
        ['Projetos ativos', '3', 'De que você participa, mais 1 arquivado', 'Ver projetos'],
        ['Tarefas pendentes', '13', 'A fazer, em andamento ou bloqueadas'],
        ['Tarefas atrasadas', '6', 'Pendentes com o prazo vencido'],
      ],
      covers: 'Tarefas dos projetos ativos de que você participa.',
      shortcuts: ['Ver seus projetos'],
      audited: false,
    },
  ]) {
    test(`shows ${role} what the role may read, and says what the numbers cover`, async ({
      page,
    }) => {
      const console = watchConsole(page);
      const overview = await openOverview(page, as(role));

      await expect(page.getByText(subtitle)).toBeVisible();
      await expect(numbers(page)).toBeVisible();
      await expect(numbers(page)).toHaveAccessibleName(title);
      expect(await numbersShown(page)).toEqual(tiles);
      await expect(progress(page)).toContainText(covers);
      await expect(page.locator('.nx-page-header__actions').getByRole('link')).toHaveText(
        shortcuts,
      );
      await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText(label);
      await expect(usage(page)).toContainText('3 de 5');
      await expect(activity(page)).toHaveCount(audited ? 1 : 0);
      // Um papel que não recebe a trilha não a pede.
      expect(overview.requests.filter((request) => request.startsWith('audit'))).toHaveLength(
        audited ? 1 : 0,
      );
      console.expectClean();
    });
  }

  test('says what happened, by whom, and leads to the project an event names', async ({ page }) => {
    await openOverview(page);

    const events = activity(page).getByRole('listitem');
    await expect(events.locator('.nx-activity__text')).toHaveText([
      'Você criou um projeto',
      'Ana Souza arquivou um projeto',
      'Ana Souza alterou o papel de uma pessoa, de Membro para Gestor',
      /^Pessoa \(final [0-9a-f]{4}\) concluiu uma tarefa$/,
      'A equipe que opera o Nexus reativou a organização',
    ]);
    await expect(events.nth(0).getByRole('link', { name: 'Abrir projeto' })).toHaveAttribute(
      'href',
      `/project?organization=${AURORA.id}&project=${PORTAL_ID}`,
    );
    await expect(events.nth(1).getByRole('link', { name: 'Abrir projeto' })).toHaveAttribute(
      'href',
      `/project?organization=${AURORA.id}&project=${ARCHIVE_ID}`,
    );
    // Uma troca de papel, uma tarefa e a organização não nomeiam projeto: não levam a lugar nenhum.
    await expect(events.getByRole('link')).toHaveCount(2);
    // O cartão mostra os últimos eventos, e leva a todos eles.
    await expect(
      activity(page).getByRole('link', { name: 'Ver o histórico completo' }),
    ).toHaveAttribute('href', `/audit?organization=${AURORA.id}`);
    await expect(events.nth(0).locator('time')).toHaveAttribute(
      'datetime',
      '2027-01-20T11:00:00.000Z',
    );
  });

  test('a new event the interface has no words for is said to be unknown, never shown as a code', async ({
    page,
  }) => {
    const overview = await openOverview(page);
    const [event] = overview.audit.items;
    overview.audit = { items: [{ ...event, action: 'project.<b>merged</b>' }], nextCursor: null };
    await page.reload();

    await expect(activity(page).getByRole('listitem')).toContainText(
      'Você fez uma ação que esta tela ainda não sabe descrever',
    );
    await expect(activity(page)).not.toContainText('merged');
  });

  test('draws each state in proportion to its number, and shows none that has no task', async ({
    page,
  }) => {
    const overview = await openOverview(page, AURORA, {
      summary: {
        ...summaryOf('OWNER'),
        tasks: { todo: 25, inProgress: 0, blocked: 25, done: 50, canceled: 0, overdue: 0 },
      },
    });
    // A barra entra crescendo: a proporção só existe depois que o crescimento termina.
    const widths = () =>
      progress(page)
        .locator('.nx-share-bar')
        .evaluate(async (bar) => {
          await Promise.all(bar.getAnimations({ subtree: true }).map(({ finished }) => finished));
          const whole = bar.getBoundingClientRect().width;
          return [...bar.querySelectorAll('rect[class^="nx-share--"]')].map((part) => [
            part.getAttribute('class'),
            Math.round((part.getBoundingClientRect().width / whole) * 100),
          ]);
        });

    await expect(progress(page)).toBeVisible();
    expect(await widths()).toEqual([
      ['nx-share--done', 50],
      ['nx-share--blocked', 25],
      ['nx-share--waiting', 25],
    ]);
    // O que não tem tarefa não é desenhado, e ainda assim é escrito.
    await expect(
      progress(page).getByRole('listitem').filter({ hasText: 'Em andamento' }),
    ).toHaveText('Em andamento0');
    await expect(numbers(page)).toContainText('Nenhum prazo vencido');
    await expect(progress(page)).not.toContainText('cancelada');

    // Uma tarefa entre mil ainda está lá para ser vista.
    overview.summary = {
      ...summaryOf('OWNER'),
      tasks: { todo: 0, inProgress: 0, blocked: 1, done: 999, canceled: 1, overdue: 1 },
    };
    await page.reload();
    await expect(progress(page)).toContainText('999 de 1.000 tarefas concluídas');
    await expect(progress(page)).toContainText('1 tarefa cancelada fica fora desta conta.');
    const [, blocked] = await widths();
    expect(blocked[0]).toBe('nx-share--blocked');
    expect(blocked[1]).toBeGreaterThanOrEqual(1);
  });

  test.describe('first access', () => {
    test('takes whoever created the organization from the first project to the first task', async ({
      page,
    }) => {
      const console = watchConsole(page);
      const overview = await openOverview(page, AURORA, {
        summary: emptySummaryOf('OWNER'),
        usage: { ...USAGE, activeProjects: 0, slotsLeft: 5 },
        audit: { items: [], nextCursor: null },
      });

      const steps = firstSteps(page).getByRole('listitem');
      await expect(firstSteps(page)).toContainText('0 de 3 feitos');
      await expect(steps.getByRole('heading')).toHaveText([
        'Crie um projeto',
        'Convide quem vai trabalhar com você',
        'Escreva as primeiras tarefas',
      ]);
      // Uma tarefa vive em um projeto: sem um, o último passo diz o que vem, e não leva a lugar
      // nenhum.
      await expect(firstSteps(page).getByRole('link')).toHaveText([
        'Criar projeto',
        'Convidar pessoas',
      ]);
      // Nenhuma parede de zeros ao lado dos passos, e nenhum evento inventado.
      await expect(numbers(page)).toHaveCount(0);
      await expect(progress(page)).toHaveCount(0);
      await expect(activity(page)).toContainText('Nenhuma atividade registrada ainda.');

      overview.summary = {
        ...emptySummaryOf('OWNER'),
        projects: { active: 1, archived: 0 },
        activeMembers: 2,
      };
      await page.reload();
      await expect(firstSteps(page)).toContainText('2 de 3 feitos');
      await expect(steps.getByRole('heading')).toHaveText([
        'Crie um projeto (feito)',
        'Convide quem vai trabalhar com você (feito)',
        'Escreva as primeiras tarefas',
      ]);
      await expect(firstSteps(page).getByRole('link')).toHaveText(['Abrir projetos']);
      await expect(firstSteps(page).getByRole('link')).toHaveAttribute(
        'href',
        `/projects?organization=${AURORA.id}`,
      );

      // A primeira tarefa encerra isso, de vez.
      overview.summary = {
        ...overview.summary,
        tasks: { todo: 1, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 },
      };
      await page.reload();
      await expect(progress(page)).toContainText('0 de 1 tarefa concluída');
      await expect(firstSteps(page)).toHaveCount(0);
      console.expectClean();
    });

    test('tells somebody who cannot create a project who adds them to one', async ({ page }) => {
      await openOverview(page, as('MEMBER'), { summary: emptySummaryOf('MEMBER') });

      await expect(
        page.getByRole('heading', { name: 'Você ainda não participa de nenhum projeto' }),
      ).toBeVisible();
      await expect(page.getByRole('main')).toContainText(
        'Quando quem conduz um projeto adicionar você como participante',
      );
      await expect(firstSteps(page)).toHaveCount(0);
      await expect(numbers(page)).toHaveCount(0);
    });
  });

  test.describe('shortcuts', () => {
    test('"Novo projeto" opens the creation, once, and gives the focus back when it is closed', async ({
      page,
    }) => {
      await openOverview(page);
      await simulateWorkspace(page, AURORA.id);

      await page.getByRole('link', { name: 'Novo projeto' }).click();

      const dialog = page.getByRole('dialog', { name: 'Novo projeto' });
      await expect(dialog).toBeVisible();
      await expect(dialog.getByLabel('Nome')).toBeFocused();
      await expect(page).toHaveURL(`/projects?organization=${AURORA.id}`);

      await dialog.getByRole('button', { name: 'Cancelar' }).click();
      await expect(dialog).toBeHidden();
      await expect(page.getByRole('button', { name: 'Novo projeto' })).toBeFocused();
      // A marca foi lida uma vez: uma recarga é uma visita à lista, e não outra criação.
      await page.reload();
      await expect(page.getByRole('list', { name: 'Projetos' })).toBeVisible();
      await expect(page.getByRole('dialog')).toHaveCount(0);
    });

    test('"Convidar pessoa" opens the invitation, and gives the focus back when it is closed', async ({
      page,
    }) => {
      await openOverview(page);
      await simulatePeople(page, AURORA.id);

      await page.getByRole('link', { name: 'Convidar pessoa' }).click();

      const dialog = page.getByRole('dialog', { name: 'Convidar pessoa' });
      await expect(dialog).toBeVisible();
      await expect(page).toHaveURL(`/members?organization=${AURORA.id}`);

      await dialog.getByRole('button', { name: 'Cancelar' }).click();
      await expect(dialog).toBeHidden();
      await expect(page.getByRole('button', { name: 'Convidar pessoa' })).toBeFocused();
    });

    test('a mark typed into the address opens nothing for a role that does not create', async ({
      page,
    }) => {
      await signedInWith(page, { organizations: [as('MEMBER')] });
      await simulateWorkspace(page, AURORA.id);

      await page.goto(`/projects?organization=${AURORA.id}&new=1`);

      await expect(page.getByRole('list', { name: 'Projetos' })).toBeVisible();
      await expect(page).toHaveURL(`/projects?organization=${AURORA.id}`);
      await expect(page.getByRole('dialog')).toHaveCount(0);
    });
  });

  test('the numbers fill their rows, whatever the width and the size of the letters', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'The widths are iterated inside the desktop project.');
    // Quatro números para o proprietário, e três para um leitor, que não é informado de quantos
    // membros há. Um lugar vazio em uma linha mostraria a cor das divisórias como um bloco cinza.
    for (const role of ['OWNER', 'VIEWER']) {
      await openOverview(page, as(role));
      await expect(numbers(page)).toBeVisible();
      for (const letters of ['100%', '125%', '200%']) {
        for (const width of [360, 768, 1024, 1440]) {
          await page.setViewportSize({ width, height: 900 });
          const rows = await page.evaluate((size) => {
            document.documentElement.style.fontSize = size;
            const grid = document.querySelector('.nx-stats');
            const ends = new Map();
            for (const item of grid.children) {
              const { top, right } = item.getBoundingClientRect();
              ends.set(Math.round(top), Math.round(right));
            }
            const limit = Math.round(grid.getBoundingClientRect().right);
            return { limit, ends: [...ends.values()] };
          }, letters);
          const where = `${role}, ${width} px, letters at ${letters}`;
          expect(rows.ends, where).toEqual(rows.ends.map(() => rows.limit));
          // Uma linha onde eles cabem lado a lado, duas onde não cabem.
          const together = width > 360 && letters === '100%';
          const apart = width === 360 || letters === '200%';
          if (together || apart) {
            expect(rows.ends, where).toHaveLength(together ? 1 : 2);
          }
        }
      }
    }
  });

  test.describe('failures', () => {
    test('one part that fails says so in its place, and is read again alone', async ({ page }) => {
      const reference = 'c0ffee00-0000-4000-8000-000000000003';
      const overview = await openOverview(page, AURORA, {
        summary: problem(503, 'platform.dependency_unavailable', reference),
      });

      const failed = numbersCard(page);
      await expect(failed.getByRole('heading', { level: 2 })).toHaveText('Números da organização');
      const alert = failed.getByRole('alert');
      await expect(alert).toContainText('Serviço temporariamente indisponível');
      await expect(alert).toContainText(reference);
      // As outras partes estão lá, e nada faz as vezes dos números que não foram lidos.
      await expect(usage(page)).toContainText('3 de 5');
      await expect(activity(page).getByRole('listitem')).toHaveCount(5);
      await expect(numbers(page)).toHaveCount(0);
      await expect(progress(page)).toHaveCount(0);
      const before = overview.requests.length;

      overview.summary = summaryOf('OWNER');
      await failed.getByRole('button', { name: 'Tentar novamente' }).click();

      await expect(numbers(page)).toBeVisible();
      await expect(page.getByRole('alert')).toHaveCount(0);
      expect(overview.requests.slice(before)).toEqual([
        expect.stringMatching(/^summary\?today=\d{4}-\d{2}-\d{2}$/),
      ]);
      // O botão que tinha o foco sumiu; o foco fica na parte que ele pediu.
      expect(
        await page.evaluate(() => document.activeElement?.classList.contains('nx-loaded-region')),
      ).toBe(true);
    });

    test('an answer without one of the numbers is a failure, never a number made up', async ({
      page,
    }) => {
      const { overdue, ...tasks } = summaryOf('OWNER').tasks;
      expect(overdue).toBe(6);
      await openOverview(page, AURORA, { summary: { ...summaryOf('OWNER'), tasks } });

      await expect(page.getByRole('alert')).toBeVisible();
      await expect(numbers(page)).toHaveCount(0);
      await expect(page.getByRole('main')).not.toContainText(/undefined|NaN|null/);
    });

    test('a suspension found by one part replaces the whole page', async ({ page }) => {
      await signedInWith(page);
      const overview = await simulateOverview(page, AURORA, {
        usage: problem(403, 'tenant.suspended'),
      });
      await page.goto(overviewOf(AURORA));

      await expect(page.getByRole('alert').getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(numbers(page)).toHaveCount(0);
      await expect(activity(page)).toHaveCount(0);
      await expect(page.getByRole('link', { name: 'Novo projeto' })).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
      // Uma leitura de cada parte, e mais nada de uma organização que não aceita operações.
      expect(overview.requests).toHaveLength(3);
    });

    test('a session that ended is announced once, and the numbers are not made up', async ({
      page,
    }) => {
      await openOverview(page, AURORA, {
        summary: sessionExpired(),
        usage: sessionExpired(),
        audit: sessionExpired(),
      });

      await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toHaveCount(1);
      const main = page.locator('main');
      await expect(main).toContainText('Os números não puderam ser lidos agora.');
      await expect(main).toContainText('O uso do plano não pôde ser lido agora.');
      await expect(main).toContainText('As atividades recentes não puderam ser lidas agora.');
      await expect(main.locator('.nx-stats')).toHaveCount(0);
    });

    test('every part can be read again when the person comes back signed in', async ({ page }) => {
      const overview = await openOverview(page, AURORA, {
        summary: sessionExpired(),
        usage: sessionExpired(),
        audit: sessionExpired(),
      });
      const dialog = page.getByRole('dialog', { name: 'Sua sessão terminou' });
      await expect(dialog).toBeVisible();
      Object.assign(overview, {
        summary: summaryOf('OWNER'),
        usage: USAGE,
        audit: { items: latestEvents(), nextCursor: null },
      });

      // A pessoa entrou na outra aba e voltou a esta.
      await page.evaluate(() => window.dispatchEvent(new Event('focus')));
      await expect(dialog).toHaveCount(0);
      await expect(page.locator('.nx-toast[role="status"]')).toContainText('Sessão restabelecida');

      for (const part of [numbersCard(page), usage(page), activity(page)]) {
        await part.getByRole('button', { name: 'Tentar novamente' }).click();
      }

      await expect(numbers(page)).toBeVisible();
      await expect(usage(page)).toContainText('3 de 5');
      await expect(activity(page).getByRole('listitem')).toHaveCount(5);
      await expect(
        page.locator('main').getByRole('button', { name: 'Tentar novamente' }),
      ).toHaveCount(0);
    });

    test('explains that the organizations could not be read, and reads them again on retry', async ({
      page,
    }) => {
      await answerSession(page, signedIn());
      let answer = problem(
        503,
        'platform.dependency_unavailable',
        'c0ffee00-0000-4000-8000-000000000003',
      );
      await page.route('**/app/api/v1/organizations', (route) => route.fulfill(answer));
      const overview = await simulateOverview(page, AURORA);

      await page.goto(overviewOf(AURORA));

      const alert = page.getByRole('alert');
      await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
        'Serviço temporariamente indisponível',
      );
      await expect(alert).toContainText('c0ffee00-0000-4000-8000-000000000003');
      expect(overview.requests).toEqual([]);

      answer = { json: { items: [AURORA] } };
      await page.getByRole('button', { name: 'Tentar novamente' }).click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
      await expect(numbers(page)).toBeVisible();
    });
  });

  test('confirms a creation once and takes the mark out of the address', async ({ page }) => {
    await signedInWith(page);
    await simulateOverview(page, AURORA);

    await page.goto(`/overview?organization=${AURORA.id}&created=1`);

    const toast = page.getByRole('status').filter({ hasText: 'Organização criada' });
    await expect(toast).toContainText(`Você é a pessoa proprietária de ${AURORA.name}.`);
    await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);

    await page.reload();
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
    await expect(page.getByText('Organização criada')).toHaveCount(0);
  });

  test('confirms an accepted invitation with the role it gave', async ({ page }) => {
    await signedInWith(page);
    await simulateOverview(page, LUME);

    await page.goto(`/overview?organization=${LUME.id}&joined=1`);

    await expect(page.getByRole('status').filter({ hasText: 'Convite aceito' })).toContainText(
      `Você agora participa de ${LUME.name} como Gestor.`,
    );
    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
  });

  test('does not confirm a creation to somebody who is not the owner', async ({ page }) => {
    await signedInWith(page);
    // A LUME é uma organização em que a pessoa gerencia projetos: ninguém a criou aqui.
    await simulateOverview(page, LUME);

    await page.goto(`/overview?organization=${LUME.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(LUME.name);
    // Uma marca digitada no endereço não afirma nada que o backend não tenha dito.
    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    await expect(page.getByText('Organização criada')).toHaveCount(0);
    await expect(page.getByText('pessoa proprietária')).toHaveCount(0);
  });

  test('shows the status the backend answered, and never assumes an active one', async ({
    page,
  }) => {
    const data = page.getByRole('region', { name: 'Dados da organização' });
    await openOverview(page);
    await expect(data).toContainText(AURORA.slug);
    await expect(data).toContainText('Ativa');

    // Uma situação que esta versão da página não conhece.
    await answerOrganizations(page, [{ ...AURORA, status: 'ARCHIVED' }]);
    await page.reload();
    await expect(data).toContainText('Não informada');
    await expect(data).not.toContainText('Ativa');
    await expect(data).not.toContainText('ARCHIVED');
  });

  test('confirms nothing for an organization that could not be shown', async ({ page }) => {
    // O link da criação, aberto por alguém que não está naquela organização.
    await signedInWith(page, { organizations: [LUME] });

    await page.goto(`/overview?organization=${AURORA.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expect(page.getByText('Organização criada')).toHaveCount(0);
  });

  test('explains a suspended organization and asks for nothing of it', async ({ page }) => {
    const console = watchConsole(page);
    const asked = organizationsAskedFor(page);
    await signedInWith(page);

    await page.goto(`/overview?organization=${VERTICE.id}`);

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    // As duas coisas que a pessoa precisa saber, palavra por palavra: o que a suspensão significa
    // para os dados dela, e quem pode desfazê-la. Um texto mais brando aqui prometeria um acesso
    // que a API recusa.
    await expect(alert.getByRole('paragraph')).toHaveText([
      'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão. Nada pode ser consultado ou alterado até a reativação.',
      'Só a equipe que opera o Nexus suspende e reativa uma organização: quem administra esta pode pedir a ela o motivo e a reativação.',
    ]);
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toHaveAttribute('href', '/organizations');
    await expect(page.getByRole('region', { name: 'Seu papel' })).toHaveCount(0);
    await expect(page.getByRole('region', { name: 'Dados da organização' })).toHaveCount(0);
    expect(asked).toEqual([]);
    console.expectClean();
  });

  test('treats an organization the person cannot see exactly like one that does not exist', async ({
    page,
  }) => {
    const stranger = '3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a';
    const asked = organizationsAskedFor(page);
    await signedInWith(page);

    await page.goto(`/overview?organization=${stranger}`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expect(page.getByText('você não participa dela')).toBeVisible();
    // Nenhum nome no cabeçalho para um identificador que o backend não listou.
    await expect(
      page.getByRole('banner').getByRole('button', { name: 'Organizações' }),
    ).toBeVisible();
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toBeVisible();
    // Nem se pergunta se ela existe: o endereço não ensina nada a quem o digitou.
    expect(asked).toEqual([]);
  });

  for (const [description, query] of [
    ['no organization', ''],
    ['a short name instead of an identifier', '?organization=estudio-aurora'],
    ['an identifier followed by a path', `?organization=${AURORA.id}/members`],
    ['a path traversal', '?organization=../../app/logout'],
    ['two organizations', `?organization=${AURORA.id}&organization=${LUME.id}`],
  ]) {
    test(`asks the backend for nothing when the address carries ${description}`, async ({
      page,
    }) => {
      await signedInWith(page);
      const asked = organizationsAskedFor(page);

      await page.goto(`/overview${query}`);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      expect(asked).toEqual([]);
    });
  }

  test('writes a name with markup as text', async ({ page }) => {
    const console = watchConsole(page);
    const hostile = { ...AURORA, name: '<img src=x onerror="document.title=\'pwned\'">' };
    await signedInWith(page, { organizations: [hostile] });
    const overview = await simulateOverview(page, hostile);
    const [event] = overview.audit.items;
    overview.audit.items = [
      {
        ...event,
        actor: { ...event.actor, identityId: VERTICE.id, currentDisplayName: hostile.name },
      },
    ];

    await page.goto(`/overview?organization=${hostile.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(hostile.name);
    await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toContainText(
      hostile.name,
    );
    await expect(activity(page)).toContainText(`${hostile.name} criou um projeto`);
    await expect(page.locator('main img, .nx-toast img')).toHaveCount(0);
    await expect(page).toHaveTitle(`${hostile.name} · Nexus`);
    console.expectClean();
  });

  test('two tabs stay on their own organizations', async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    const open = async (organization) => {
      const tab = await context.newPage();
      const asked = organizationsAskedFor(tab);
      await signedInWith(tab);
      await simulateOverview(tab, AURORA);
      await simulateOverview(tab, LUME);
      await tab.goto(`/overview?organization=${organization.id}`);
      await expect(tab.getByRole('heading', { level: 1 })).toHaveText(organization.name);
      return { tab, asked };
    };

    const first = await open(AURORA);
    const second = await open(LUME);

    // A segunda aba não mudou nada na primeira: recarregada, ela continua na própria organização.
    await first.tab.bringToFront();
    await first.tab.reload();
    await expect(first.tab.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
    await expect(
      first.tab.getByRole('button', { name: `Organização atual: ${AURORA.name}` }),
    ).toBeVisible();
    await second.tab.reload();
    await expect(second.tab.getByRole('heading', { level: 1 })).toHaveText(LUME.name);

    // Cada aba só pediu a organização do próprio endereço.
    expect(new Set(first.asked)).toEqual(new Set([AURORA.id]));
    expect(new Set(second.asked)).toEqual(new Set([LUME.id]));
    // E nada foi guardado onde outra aba pudesse ler.
    for (const { tab } of [first, second]) {
      expect(
        await tab.evaluate(() => window.localStorage.length + window.sessionStorage.length),
      ).toBe(0);
    }
  });

  test('sends a visitor without a session to the entry page, asking for no organization', async ({
    page,
  }) => {
    await answerSession(page, signedOut());
    const asked = organizationsAskedFor(page);

    await page.goto(`/overview?organization=${AURORA.id}`);

    await expect(page).toHaveURL('/');
    expect(asked).toEqual([]);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto(`/overview?organization=${AURORA.id}`);

    await expect(page).toHaveURL('/?session=expired');
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await signedInWith(page);
    await simulateOverview(page, AURORA);
    await page.goto(`/overview?organization=${AURORA.id}&created=1`);
    await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toBeVisible();
    await expect(progress(page)).toBeVisible();
    await expect(activity(page).getByRole('listitem')).toHaveCount(5);
    await expect(usage(page).getByRole('meter')).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem in the first access and with a part that failed', async ({
    page,
  }) => {
    await openOverview(page, AURORA, {
      summary: emptySummaryOf('OWNER'),
      audit: problem(503, 'platform.dependency_unavailable'),
    });
    await expect(firstSteps(page)).toBeVisible();
    await expect(page.getByRole('alert')).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem in the suspended and in the not found states', async ({
    page,
  }) => {
    await signedInWith(page);
    await page.goto(overviewOf(VERTICE));
    await expect(page.getByRole('alert')).toBeVisible();
    await expectAccessible(page);

    await page.goto('/overview');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expectAccessible(page);
  });
});
