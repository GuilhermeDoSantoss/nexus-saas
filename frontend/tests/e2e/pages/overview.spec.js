/**
 * The page of one organization (`/overview?organization=<id>`): the organization named in the
 * address and no other, the suspended one, the one the person cannot see, and two tabs on two
 * organizations. The backend answers are simulated (tests/e2e/support/backend.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  LUME,
  VERTICE,
  answerOrganization,
  answerSession,
  problem,
  sessionExpired,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';

/** The requests of a page that name an organization in their path, by identifier. */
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

test.describe('organization page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('shows the organization of the address and the role of the person in it', async ({
    page,
  }) => {
    const console = watchConsole(page);
    await signedInWith(page);
    await answerOrganization(page, LUME.id, LUME);

    await page.goto(`/overview?organization=${LUME.id}`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(LUME.name);
    await expect(page).toHaveTitle(`${LUME.name} · Nexus`);
    const role = page.getByRole('region', { name: 'Seu papel' });
    await expect(role).toContainText('Gestor');
    await expect(role).toContainText(
      'Cria projetos e conduz os projetos de que participa: tarefas, responsáveis e participantes.',
    );
    const data = page.getByRole('region', { name: 'Dados da organização' });
    await expect(data).toContainText(LUME.slug);
    await expect(data).toContainText('Ativa');
    await expect(page.getByRole('region', { name: 'Em construção' })).toContainText(
      'As telas de planos e de auditoria desta organização ainda estão sendo construídas.',
    );
    await expect(page.locator('#overview-content')).not.toHaveAttribute('aria-busy');
    await expect(
      page.getByRole('button', { name: `Organização atual: ${LUME.name}` }),
    ).toBeVisible();
    console.expectClean();
  });

  test('confirms a creation once and takes the mark out of the address', async ({ page }) => {
    await signedInWith(page);
    await answerOrganization(page, AURORA.id, AURORA);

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
    await answerOrganization(page, LUME.id, LUME);

    await page.goto(`/overview?organization=${LUME.id}&joined=1`);

    await expect(page.getByRole('status').filter({ hasText: 'Convite aceito' })).toContainText(
      `Você agora participa de ${LUME.name} como Gestor.`,
    );
    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
  });

  test('does not confirm a creation to somebody who is not the owner', async ({ page }) => {
    await signedInWith(page);
    // LUME is an organization in which the person manages projects: nobody created it here.
    await answerOrganization(page, LUME.id, LUME);

    await page.goto(`/overview?organization=${LUME.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(LUME.name);
    // A mark typed into the address states nothing the backend did not say.
    await expect(page).toHaveURL(`/overview?organization=${LUME.id}`);
    await expect(page.getByText('Organização criada')).toHaveCount(0);
    await expect(page.getByText('pessoa proprietária')).toHaveCount(0);
  });

  test('shows the status the backend answered, and never assumes an active one', async ({
    page,
  }) => {
    await signedInWith(page);
    const data = page.getByRole('region', { name: 'Dados da organização' });

    await answerOrganization(page, AURORA.id, { ...AURORA, status: 'SUSPENDED' });
    await page.goto(`/overview?organization=${AURORA.id}`);
    await expect(data).toContainText('Suspensa');
    await expect(data).not.toContainText('Ativa');

    // A status this version of the page does not know.
    await answerOrganization(page, LUME.id, { ...LUME, status: 'ARCHIVED' });
    await page.goto(`/overview?organization=${LUME.id}`);
    await expect(data).toContainText('Não informada');
    await expect(data).not.toContainText('Ativa');
    await expect(data).not.toContainText('ARCHIVED');
  });

  test('confirms nothing for an organization that could not be shown', async ({ page }) => {
    await signedInWith(page);
    await answerOrganization(page, LUME.id, problem(404, 'tenant.not_found'));

    await page.goto(`/overview?organization=${LUME.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expect(page.getByText('Organização criada')).toHaveCount(0);
  });

  test('explains a suspended organization and shows nothing else of it', async ({ page }) => {
    const console = watchConsole(page);
    await signedInWith(page);
    await answerOrganization(page, VERTICE.id, problem(403, 'tenant.suspended'));

    await page.goto(`/overview?organization=${VERTICE.id}`);

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    // The two things the person needs to know, word for word: what the suspension means for
    // their data, and who can lift it. A softer text here would promise access that the API
    // refuses.
    await expect(alert.getByRole('paragraph')).toHaveText([
      'Os dados estão preservados, mas a organização não aceita operações enquanto durar a suspensão. Nada pode ser consultado ou alterado até a reativação.',
      'Só a equipe que opera o Nexus suspende e reativa uma organização: quem administra esta pode pedir a ela o motivo e a reativação.',
    ]);
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toHaveAttribute('href', '/organizations');
    await expect(page.getByRole('region', { name: 'Seu papel' })).toHaveCount(0);
    await expect(page.getByRole('region', { name: 'Dados da organização' })).toHaveCount(0);
    // The refusal is the expected answer here, and the only thing the console may hold.
    expect(console.problems.filter((problem) => !problem.includes('403'))).toEqual([]);
  });

  test('treats an organization the person cannot see exactly like one that does not exist', async ({
    page,
  }) => {
    const stranger = '3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a';
    await signedInWith(page);
    await answerOrganization(page, stranger, problem(404, 'tenant.not_found'));

    await page.goto(`/overview?organization=${stranger}`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expect(page.getByText('você não participa dela')).toBeVisible();
    // No name in the header for an identifier the backend did not list.
    await expect(
      page.getByRole('banner').getByRole('button', { name: 'Organizações' }),
    ).toBeVisible();
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toBeVisible();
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
    await answerOrganization(page, hostile.id, hostile);

    await page.goto(`/overview?organization=${hostile.id}&created=1`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(hostile.name);
    await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toContainText(
      hostile.name,
    );
    await expect(page.locator('main img, .nx-toast img')).toHaveCount(0);
    await expect(page).toHaveTitle(`${hostile.name} · Nexus`);
    console.expectClean();
  });

  test('explains a failure and loads again on retry', async ({ page }) => {
    await signedInWith(page);
    let answer = problem(
      503,
      'platform.dependency_unavailable',
      'c0ffee00-0000-4000-8000-000000000003',
    );
    await page.route(`**/app/api/v1/organizations/${AURORA.id}`, (route) =>
      // An organization has a `status` of its own, a word; a refusal has the HTTP one, a number.
      route.fulfill(typeof answer.status === 'number' ? answer : { json: answer }),
    );

    await page.goto(`/overview?organization=${AURORA.id}`);

    const alert = page.getByRole('alert');
    await expect(alert.getByRole('heading', { level: 1 })).toHaveText(
      'Serviço temporariamente indisponível',
    );
    await expect(alert).toContainText('c0ffee00-0000-4000-8000-000000000003');
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toBeVisible();

    answer = AURORA;
    await page.getByRole('button', { name: 'Tentar novamente' }).click();

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
  });

  test('two tabs stay on their own organizations', async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
    const open = async (organization) => {
      const tab = await context.newPage();
      const asked = organizationsAskedFor(tab);
      await signedInWith(tab);
      await answerOrganization(tab, AURORA.id, AURORA);
      await answerOrganization(tab, LUME.id, LUME);
      await tab.goto(`/overview?organization=${organization.id}`);
      await expect(tab.getByRole('heading', { level: 1 })).toHaveText(organization.name);
      return { tab, asked };
    };

    const first = await open(AURORA);
    const second = await open(LUME);

    // The second tab changed nothing in the first: reloaded, it is still on its organization.
    await first.tab.bringToFront();
    await first.tab.reload();
    await expect(first.tab.getByRole('heading', { level: 1 })).toHaveText(AURORA.name);
    await expect(
      first.tab.getByRole('button', { name: `Organização atual: ${AURORA.name}` }),
    ).toBeVisible();
    await second.tab.reload();
    await expect(second.tab.getByRole('heading', { level: 1 })).toHaveText(LUME.name);

    // Each tab asked only for the organization of its own address.
    expect(new Set(first.asked)).toEqual(new Set([AURORA.id]));
    expect(new Set(second.asked)).toEqual(new Set([LUME.id]));
    // And nothing was kept where another tab could read it.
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
    await answerOrganization(page, AURORA.id, AURORA);
    await page.goto(`/overview?organization=${AURORA.id}&created=1`);
    await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toBeVisible();

    await expectAccessible(page);
  });

  test('has no accessibility problem in the suspended and in the not found states', async ({
    page,
  }) => {
    await signedInWith(page);
    await answerOrganization(page, VERTICE.id, problem(403, 'tenant.suspended'));
    await page.goto(`/overview?organization=${VERTICE.id}`);
    await expect(page.getByRole('alert')).toBeVisible();
    await expectAccessible(page);

    await page.goto('/overview');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    await expectAccessible(page);
  });
});
