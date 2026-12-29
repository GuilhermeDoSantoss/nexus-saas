/**
 * The plan of an organization, end to end, on the built interface served by the real application
 * with the real identity provider: the limit and the usage on the page are the ones the
 * application enforces, they follow the projects that are created and archived, and every member
 * reads the same numbers. Nothing is simulated.
 *
 * It is also where the limit of FREE that the interface presents (src/shared/utils/plans.js) is
 * compared with the one the application answers: the API has no route for the offer of the plans,
 * so nothing else would notice that the two had come to differ.
 *
 * Only FREE is seen here: the organization of these scenarios never buys. PRO in force, after a
 * confirmed purchase, is seen in ./payments.spec.js, and the other situations of PRO with simulated
 * answers (../pages/plan.spec.js).
 *
 * Preconditions and data: the ones of ./overview.spec.js. The scenarios run in order.
 */
import { expect, test } from '@playwright/test';
import { PLANS } from '../../../src/shared/utils/plans.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { archiveProject, createProject } from '../support/runtime-api.js';
import {
  LIMIT_SPENT,
  laboratory,
  leaveAsFound,
  withCarlaAsMember,
} from '../support/runtime-laboratory.js';
import { BRUNO, CARLA, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

const LIMIT = PLANS.FREE.activeProjectLimit;

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** Waits until the page shows these numbers: the limit, what is in use and what is left. */
async function expectNumbers(page, { used }) {
  await expect(
    page.getByRole('region', { name: 'Consumo' }).locator('.nx-stats__value'),
  ).toHaveText([String(LIMIT), String(used), String(LIMIT - used)]);
}

test('the owner reads the limit the application enforces, and usage that follows the projects', async ({
  page,
  browser,
}) => {
  await signIn(page, BRUNO);
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  await leaveAsFound(page, organization.id);
  await withCarlaAsMember(page, browser, organization.id);
  const first = await createProject(page, organization.id, { name: `Plano A ${RUN}` });
  await createProject(page, organization.id, { name: `Plano B ${RUN}` });
  const console = watchConsole(page);

  await page.goto(`/overview?organization=${organization.id}`);
  await page
    .getByRole('navigation', { name: 'Seções da organização' })
    .getByRole('link', { name: 'Plano' })
    .click();

  await expect(page).toHaveURL(`/plan?organization=${organization.id}`);
  await expect(page.getByRole('region', { name: 'Plano em vigor' })).toContainText(
    'FREEValidadeSem prazo',
  );
  await expectNumbers(page, { used: 2 });
  const comparison = page.getByRole('region', { name: 'FREE e PRO' });
  await expect(comparison.getByRole('columnheader', { name: 'FREE' })).toContainText('Em vigor');
  await expect(comparison).toContainText('A contratação pelo Nexus ainda não está disponível.');
  await expectAccessible(page);

  // An archived project gives its slot back.
  await archiveProject(page, organization.id, first.id);
  await page.reload();
  await expectNumbers(page, { used: 1 });
  console.expectClean();
});

test('a member who takes part in no project reads the same numbers, and who contracts', async ({
  page,
}) => {
  test.skip(!organization, 'Needs the organization set up by the first scenario of this run.');
  await signIn(page, CARLA);

  await page.goto(`/plan?organization=${organization.id}`);

  // Her list of projects is empty; the plan counts the ones of the whole organization.
  await expectNumbers(page, { used: 1 });
  await expect(page.getByRole('region', { name: 'Consumo' })).toContainText(
    'Na organização inteira',
  );
  const comparison = page.getByRole('region', { name: 'FREE e PRO' });
  await expect(comparison).toContainText(
    'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização.',
  );
  await expect(comparison).toContainText('Ainda não disponível');
});

test('the laboratory is left without active projects', async ({ page }) => {
  test.skip(!organization, 'Needs the organization set up by the first scenario of this run.');
  await signIn(page, BRUNO);

  await leaveAsFound(page, organization.id);

  await page.goto(`/plan?organization=${organization.id}`);
  await expectNumbers(page, { used: 0 });
});
