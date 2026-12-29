/**
 * The plan of one organization (`/plan?organization=<id>`): the plan in force and its period, the
 * usage of its limit, FREE and PRO side by side, and what each role reads about contracting. The
 * backend answers are simulated (tests/e2e/support/plan.js); the PRO situations can only be seen
 * this way until a payment can be confirmed.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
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
import {
  FREE_ABOVE_THE_LIMIT,
  FREE_FULL,
  FREE_WITH_ROOM,
  PRO_IN_FORCE,
  simulatePlan,
} from '../support/plan.js';
import { simulateWorkspace } from '../support/workspace.js';

/** The address of the page of the plan of an organization. */
const planOf = ({ id }) => `/plan?organization=${id}`;

const ROLES = ['OWNER', 'ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'];

/** The regions of the page, by the name a screen reader gives each. */
const planInForce = (page) => page.getByRole('region', { name: 'Plano em vigor' });
const consumption = (page) => page.getByRole('region', { name: 'Consumo' });
const comparison = (page) => page.getByRole('region', { name: 'FREE e PRO' });
const table = (page) => comparison(page).getByRole('table', { name: 'O que cada plano oferece' });

/**
 * Opens the page with the simulated backend.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ role?: string, answers?: object }} [options] the role of the person, and the two
 *   answers of the plan
 */
async function openPlan(page, { role = 'OWNER', answers } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const plan = await simulatePlan(page, AURORA.id, answers);
  await page.goto(planOf(AURORA));
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Plano e consumo');
  return plan;
}

/** What each number says: its label, its value and what it covers. */
const numbersShown = (page) =>
  consumption(page)
    .locator('.nx-stats__item')
    .evaluateAll((items) =>
      items.map((item) => [
        item.querySelector('dt').textContent,
        ...[...item.querySelectorAll('dd')].map((line) => line.textContent.trim()),
      ]),
    );

/** An instant as the page writes it, computed by the browser that shows it. */
const written = (page, instant) =>
  page.evaluate(
    (value) =>
      new Intl.DateTimeFormat('pt-BR', {
        day: 'numeric',
        month: 'short',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      }).format(new Date(value)),
    instant,
  );

test.describe('plan and usage', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('shows the FREE plan, how much of it is in use and what each plan offers', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const plan = await openPlan(page);

    await expect(page).toHaveTitle(`Plano e consumo · ${AURORA.name} · Nexus`);
    await expect(planInForce(page).locator('.nx-plan__name')).toHaveText('FREE');
    await expect(planInForce(page)).toContainText('Sem prazo');
    // The three numbers of the simulated answer differ: one in the place of another fails here.
    expect(await numbersShown(page)).toEqual([
      ['Limite do plano', '5', 'Projetos ativos'],
      ['Em uso', '2', 'Na organização inteira'],
      ['Vagas disponíveis', '3', 'Para novos projetos'],
    ]);
    await expect(consumption(page).getByRole('meter')).toHaveAttribute(
      'aria-valuetext',
      '2 de 5 projetos ativos',
    );
    await expect(table(page).getByRole('row', { name: /^Projetos ativos/ })).toContainText(
      'Até 5Até 50',
    );
    await expect(table(page).getByRole('row', { name: /^Preço/ })).toContainText(/R\$\s49,90/);
    await expect(table(page).getByRole('row', { name: /^Validade/ })).toContainText(
      '30 dias a partir da confirmação do pagamento',
    );
    // Read as drawn: the labels of a table of data are in capitals, and names of plans are not.
    await expect(table(page).getByRole('columnheader', { name: 'FREE' })).toHaveText(
      /^FREE\s*Em vigor$/,
      { useInnerText: true },
    );
    await expect(table(page).getByRole('columnheader', { name: 'PRO' })).not.toContainText(
      'Em vigor',
    );
    await expect(page.locator('#plan-content')).not.toHaveAttribute('aria-busy');
    // One read of the plan and one of the usage, and nothing else of the organization.
    expect([...plan.requests].sort()).toEqual(['GET subscription', 'GET usage']);
    console.expectClean();
  });

  test('shows the PRO period with its hours, and does not offer another one before it ends', async ({
    page,
  }) => {
    await openPlan(page, { answers: PRO_IN_FORCE });
    const { startsAt, endsAt } = PRO_IN_FORCE.subscription.period;

    await expect(planInForce(page).locator('.nx-plan__name')).toHaveText('PRO');
    await expect(planInForce(page).locator('time')).toHaveText([
      await written(page, startsAt),
      await written(page, endsAt),
    ]);
    await expect(planInForce(page)).toContainText('Não há renovação automática.');
    await expect(planInForce(page)).toContainText(
      'a organização volta ao FREE com projetos, dados e histórico preservados',
    );
    expect((await numbersShown(page)).map(([, value]) => value)).toEqual(['50', '12', '38']);
    await expect(table(page).getByRole('columnheader', { name: 'PRO' })).toContainText('Em vigor');
    await expect(comparison(page)).toContainText(
      `O PRO está em vigor até ${await written(page, endsAt)}. Uma nova contratação só é possível depois do fim do período.`,
    );
  });

  test('at the limit, says that no project can be created and what frees a slot', async ({
    page,
  }) => {
    await openPlan(page, { answers: FREE_FULL });

    expect(await numbersShown(page)).toEqual([
      ['Limite do plano', '5', 'Projetos ativos'],
      ['Em uso', '5', 'Na organização inteira'],
      ['Vagas disponíveis', '0', 'Nenhum projeto novo pode ser criado'],
    ]);
    await expect(consumption(page)).toContainText('o arquivamento libera a vaga');
    await expect(consumption(page)).not.toContainText('acima do limite');
  });

  test('above the limit, says by how much and that nothing was lost', async ({ page }) => {
    await openPlan(page, { answers: FREE_ABOVE_THE_LIMIT });

    expect((await numbersShown(page))[1]).toEqual([
      'Em uso',
      '12',
      'Na organização inteira, 7 acima do limite',
    ]);
    await expect(consumption(page)).toContainText(
      'Nada foi apagado, e os projetos existentes continuam funcionando.',
    );
    await expect(consumption(page).getByRole('meter')).toHaveAttribute(
      'aria-valuetext',
      '12 de 5 projetos ativos',
    );
  });

  for (const role of ROLES) {
    test(`the role ${role} reads the plan, who contracts PRO, and that nobody can yet`, async ({
      page,
    }) => {
      await openPlan(page, { role });

      expect((await numbersShown(page)).map(([, value]) => value)).toEqual(['5', '2', '3']);
      await expect(table(page)).toBeVisible();
      await expect(comparison(page).getByText('Ainda não disponível')).toHaveCount(1);
      await expect(comparison(page)).toContainText(
        role === 'OWNER'
          ? 'esse é o seu papel nesta organização. A contratação pelo Nexus ainda não está disponível.'
          : 'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização. A contratação pelo Nexus ainda não está disponível.',
      );
      // Nothing on the page pretends to contract: there is no control in it for anybody.
      await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
      await expect(page.getByRole('main').getByRole('link')).toHaveCount(0);
    });
  }

  test('is a section of the organization, reached from the navigation and from the usage card', async ({
    page,
  }) => {
    await openPlan(page);
    const nav = page.getByRole('navigation', { name: 'Seções da organização' });
    await expect(nav.getByRole('link')).toHaveText([
      'Visão geral',
      'Projetos',
      'Membros',
      'Plano',
      'Auditoria',
      'Configurações',
    ]);
    await expect(nav.getByRole('link', { name: 'Plano' })).toHaveAttribute('aria-current', 'page');

    // Each simulation answers for the page about to open: the one registered last is asked first.
    await simulateWorkspace(page, AURORA.id);
    await nav.getByRole('link', { name: 'Projetos' }).click();
    await expect(page).toHaveURL(`/projects?organization=${AURORA.id}`);
    const link = page
      .getByRole('region', { name: 'Uso do plano' })
      .getByRole('link', { name: 'Ver plano e consumo' });
    await expect(link).toBeVisible();
    await simulatePlan(page, AURORA.id);
    await link.click();

    await expect(page).toHaveURL(planOf(AURORA));
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Plano e consumo');
  });

  test('writes the name of the organization as text', async ({ page }) => {
    const name = '<img src=x onerror=document.title="x">';
    await signedInWith(page, { organizations: [{ ...AURORA, name }] });
    await simulatePlan(page, AURORA.id);

    await page.goto(planOf(AURORA));

    await expect(page.locator('.nx-page-header__eyebrow')).toHaveText(name);
    await expect(page).toHaveTitle(`Plano e consumo · ${name} · Nexus`);
    await expect(page.locator('main img')).toHaveCount(0);
  });

  test.describe('failures', () => {
    test('a plan that could not be read says so, keeps the comparison and is read again alone', async ({
      page,
    }) => {
      const reference = 'c0ffee00-0000-4000-8000-000000000003';
      const plan = await openPlan(page, {
        answers: { usage: problem(503, 'platform.dependency_unavailable', reference) },
      });

      const alert = planInForce(page).getByRole('alert');
      await expect(alert).toContainText('Serviço temporariamente indisponível');
      await expect(alert).toContainText(reference);
      // Half of an answer is not shown as if it were all of it.
      await expect(page.locator('.nx-plan__name')).toHaveCount(0);
      await expect(consumption(page)).toHaveCount(0);
      await expect(table(page)).toBeVisible();
      await expect(table(page)).not.toContainText('Em vigor');

      plan.usage = FREE_WITH_ROOM.usage;
      await planInForce(page).getByRole('button', { name: 'Tentar novamente' }).click();

      await expect(planInForce(page).locator('.nx-plan__name')).toHaveText('FREE');
      await expect(table(page)).toContainText('Em vigor');
      await expect(page.getByRole('alert')).toHaveCount(0);
      expect(plan.requests).toHaveLength(4);
      // The button that had the focus is gone; the focus stays in the part it asked for.
      expect(
        await page.evaluate(() => document.activeElement?.classList.contains('nx-loaded-region')),
      ).toBe(true);
    });

    test('a period that ended between the two readings is never shown as two plans', async ({
      page,
    }) => {
      const plan = await openPlan(page, {
        answers: { subscription: PRO_IN_FORCE.subscription, usage: FREE_ABOVE_THE_LIMIT.usage },
      });

      await expect(planInForce(page).getByRole('alert')).toBeVisible();
      await expect(page.locator('.nx-plan__name')).toHaveCount(0);
      await expect(table(page)).not.toContainText('Em vigor');

      Object.assign(plan, FREE_ABOVE_THE_LIMIT);
      await planInForce(page).getByRole('button', { name: 'Tentar novamente' }).click();
      await expect(planInForce(page).locator('.nx-plan__name')).toHaveText('FREE');
      await expect(table(page).getByRole('columnheader', { name: 'FREE' })).toContainText(
        'Em vigor',
      );
    });

    test('a suspension found by the reading replaces the whole page', async ({ page }) => {
      await signedInWith(page);
      await simulatePlan(page, AURORA.id, { subscription: problem(403, 'tenant.suspended') });

      await page.goto(planOf(AURORA));

      await expect(page.getByRole('alert').getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(comparison(page)).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
    });

    test('an organization the person has just left replaces the whole page', async ({ page }) => {
      await signedInWith(page);
      await simulatePlan(page, AURORA.id, { usage: problem(404, 'tenant.not_found') });

      await page.goto(planOf(AURORA));

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      await expect(comparison(page)).toHaveCount(0);
    });

    test('a session that ended is announced once, and no plan is made up', async ({ page }) => {
      await openPlan(page, {
        answers: { subscription: sessionExpired(), usage: sessionExpired() },
      });

      await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toHaveCount(1);
      await expect(page.locator('main')).toContainText(
        'O plano e o consumo não puderam ser lidos agora.',
      );
      await expect(page.locator('.nx-plan__name')).toHaveCount(0);
    });
  });

  test('explains a suspended organization and asks for nothing of it', async ({ page }) => {
    await signedInWith(page);
    const plan = await simulatePlan(page, VERTICE.id);

    await page.goto(planOf(VERTICE));

    await expect(page.getByRole('alert').getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    await expect(comparison(page)).toHaveCount(0);
    expect(plan.requests).toEqual([]);
  });

  for (const [description, query] of [
    [
      'an organization that is not of the person',
      '?organization=3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a',
    ],
    ['no organization', ''],
    ['a value that is no identifier', '?organization=estudio-aurora'],
  ]) {
    test(`shows nothing for an address with ${description}`, async ({ page }) => {
      const asked = [];
      page.on('request', (request) => {
        if (/\/organizations\/[^/]+\//.test(new URL(request.url()).pathname)) {
          asked.push(request.url());
        }
      });
      await signedInWith(page);

      await page.goto(`/plan${query}`);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      await expect(comparison(page)).toHaveCount(0);
      expect(asked).toEqual([]);
    });
  }

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto(planOf(AURORA));

    await expect(page).toHaveURL(/\/$/);
  });

  for (const [name, options] of [
    ['on FREE, for a proprietário', { answers: FREE_WITH_ROOM }],
    ['above the limit, for a leitor', { role: 'VIEWER', answers: FREE_ABOVE_THE_LIMIT }],
    ['on PRO, for a proprietário', { answers: PRO_IN_FORCE }],
    ['with a plan that could not be read', { answers: { usage: problem(500, 'internal.error') } }],
  ]) {
    test(`has no accessibility violation ${name}`, async ({ page }) => {
      await openPlan(page, options);
      await expect(page.locator('main .placeholder-glow')).toHaveCount(0);

      await expectAccessible(page);
    });
  }

  test('keeps the words of the comparison whole on the narrowest phone', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'The width is set inside the desktop project.');
    await page.setViewportSize({ width: 360, height: 800 });
    await openPlan(page, { answers: PRO_IN_FORCE });
    await expect(table(page)).toContainText('Em vigor');
    await page.evaluate(() => document.fonts.ready);

    // A word broken in the middle occupies two lines: every word of the table must fit one.
    const broken = await table(page).evaluate((element) => {
      const words = [];
      const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
      while (walker.nextNode()) {
        for (const match of walker.currentNode.data.matchAll(/\S+/g)) {
          const range = document.createRange();
          range.setStart(walker.currentNode, match.index);
          range.setEnd(walker.currentNode, match.index + match[0].length);
          if (new Set([...range.getClientRects()].map(({ top }) => Math.round(top))).size > 1) {
            words.push(match[0]);
          }
        }
      }
      return words;
    });
    expect(broken).toEqual([]);
  });
});
