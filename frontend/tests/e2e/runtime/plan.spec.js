/**
 * O plano de uma organização, de ponta a ponta, na interface construída e servida pela aplicação de
 * verdade, com o provedor de identidade de verdade: o limite e o consumo da página são os que a
 * aplicação aplica, eles acompanham os projetos criados e arquivados, e todo membro lê os mesmos
 * números. Nada é simulado.
 *
 * É também onde o limite do FREE que a interface apresenta (src/shared/utils/plans.js) é comparado
 * com o que a aplicação responde: a API não tem rota para a oferta dos planos, então nada mais
 * notaria que os dois ficaram diferentes.
 *
 * Só o FREE é visto aqui: a organização destes cenários nunca contrata. O PRO em vigor, depois de
 * uma compra confirmada, é visto em ./payments.spec.js, e as outras situações do PRO, com respostas
 * simuladas (../pages/plan.spec.js).
 *
 * Condições e dados: os de ./overview.spec.js. Os cenários rodam em ordem.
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

/** O que distingue os dados desta execução dos de todas as outras. */
const RUN = Date.now().toString(36);

const LIMIT = PLANS.FREE.activeProjectLimit;

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** Espera a página mostrar estes números: o limite, o que está em uso e o que resta. */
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
  await expect(comparison.getByRole('link', { name: 'Contratar o PRO' })).toHaveAttribute(
    'href',
    `/checkout?organization=${organization.id}`,
  );
  await expectAccessible(page);

  // Um projeto arquivado devolve a vaga.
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

  // A lista de projetos dela está vazia; o plano conta os da organização inteira.
  await expectNumbers(page, { used: 1 });
  await expect(page.getByRole('region', { name: 'Consumo' })).toContainText(
    'Na organização inteira',
  );
  const comparison = page.getByRole('region', { name: 'FREE e PRO' });
  await expect(comparison).toContainText(
    'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização.',
  );
  await expect(comparison.getByRole('link')).toHaveCount(0);
});

test('the laboratory is left without active projects', async ({ page }) => {
  test.skip(!organization, 'Needs the organization set up by the first scenario of this run.');
  await signIn(page, BRUNO);

  await leaveAsFound(page, organization.id);

  await page.goto(`/plan?organization=${organization.id}`);
  await expectNumbers(page, { used: 0 });
});
