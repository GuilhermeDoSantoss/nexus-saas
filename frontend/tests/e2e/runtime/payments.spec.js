/**
 * A compra de um plano, de ponta a ponta, contra a aplicação em execução, com o provedor de
 * identidade real e o provedor de pagamento simulado do laboratório: um Proprietário começa a
 * compra, a aplicação descobre sozinha que ela foi paga, o plano vira PRO na página que o mostra, e
 * ninguém além de um Proprietário vê o pagamento.
 *
 * Ainda não há página de checkout: a compra fala o contrato com a sessão de um navegador
 * autenticado, como essa página vai fazer. Nenhum dinheiro se move, e nada aqui afirma que o
 * provedor real responderia o mesmo.
 *
 * Pré-condições: as de ./overview.spec.js. Dados: uma organização própria a cada execução, porque o
 * plano pago dura trinta dias e não pode ser comprado duas vezes nesse tempo, e porque a
 * organização que os outros arquivos compartilham precisa continuar no FREE. Isso gasta uma das
 * criações que a aplicação permite ao Bruno, e uma das compras dele: uma execução que encontra
 * qualquer um dos dois limites esgotado aparece como ignorada.
 */
import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import { PLANS } from '../../../src/shared/utils/plans.js';
import { watchConsole } from '../support/console.js';
import {
  changeMemberRole,
  createOrganizationWithinLimit,
  csrfHeader,
} from '../support/runtime-api.js';
import { withCarlaAsMember } from '../support/runtime-laboratory.js';
import { BRUNO, CARLA, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** O que distingue os dados desta execução dos de qualquer outra. */
const RUN = Date.now().toString(36);

const NEEDS_PURCHASE = 'Needs the purchase started by the first scenario of this run.';

/** @type {{ id: string } | undefined} a organização destes cenários */
let organization;

/** @type {string | undefined} a Carla dentro da aplicação */
let carlaId;

/** @type {Record<string, any> | undefined} a compra destes cenários */
let payment;

const apiOf = (id) => `/app/api/v1/organizations/${id}`;

/** Pede o plano PRO por Pix; quem chama decide o que espera. */
async function buy(page, key) {
  return page.request.post(`${apiOf(organization.id)}/payments`, {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': key },
    // O valor não é um campo do contrato: o servidor cobra o preço do catálogo dele. O documento é
    // o sintético da documentação do provedor.
    data: { plan: 'PRO', method: 'PIX', payerDocument: '12345678909', amountCents: 1 },
  });
}

test('an owner starts a purchase at the price of the server, and repeating it is the same one', async ({
  page,
  browser,
}) => {
  await signIn(page, BRUNO);
  organization =
    (await createOrganizationWithinLimit(page, {
      name: 'Laboratório de Pagamentos',
      slug: `laboratorio-de-pagamentos-${RUN}`,
    })) ?? undefined;
  test.skip(!organization, 'The creation limit of this person is spent.');
  carlaId = await withCarlaAsMember(page, browser, organization.id);
  const key = randomUUID();

  const created = await buy(page, key);
  test.skip(created.status() === 429, 'The purchase limit of this person is spent.');
  expect(created.status(), await created.text()).toBe(201);
  const bought = await created.json();
  expect(bought).toMatchObject({
    plan: 'PRO',
    method: 'PIX',
    status: 'AWAITING_PAYMENT',
    amountCents: 4990,
    currency: 'BRL',
    periodDays: 30,
  });
  expect(bought.pixCode).toMatch(/^PIX SIMULADO - SEM VALOR/);
  expect(created.headers()['cache-control']).toContain('no-store');

  const repeated = await buy(page, key);
  expect(repeated.status(), await repeated.text()).toBe(201);
  expect((await repeated.json()).id).toBe(bought.id);
  payment = bought;

  // Ninguém perguntou ao provedor ainda: a compra sozinha não muda plano nenhum.
  const subscription = await page.request.get(`${apiOf(organization.id)}/subscription`);
  expect((await subscription.json()).plan).toBe('FREE');
});

test('the application finds the money by itself, and the plan page shows PRO', async ({ page }) => {
  test.skip(!payment, NEEDS_PURCHASE);
  await signIn(page, BRUNO);
  const address = `${apiOf(organization.id)}/payments/${payment.id}`;
  const read = async () => {
    const answer = await page.request.get(address);
    expect(answer.status(), await answer.text()).toBe(200);
    return answer.json();
  };

  // Ler nunca confirma: só faz a rotina da aplicação perguntar antes. Ela roda a cada dez segundos,
  // e sem ninguém lendo só perguntaria um minuto depois da compra.
  await expect
    .poll(async () => (await read()).status, { timeout: 40_000, intervals: [2_000] })
    .toBe('CONFIRMED');
  const confirmed = await read();
  expect(confirmed).toMatchObject({ id: payment.id, amountCents: 4990, pixCode: null });

  // A mesma compra no histórico, que não tem campo para um código que paga.
  const history = await page.request.get(`${apiOf(organization.id)}/payments`);
  expect(history.status(), await history.text()).toBe(200);
  expect(history.headers()['cache-control']).toContain('no-store');
  const listed = { ...confirmed, divergences: [], reversals: [] };
  delete listed.pixCode;
  expect(await history.json()).toEqual({ items: [listed], nextCursor: null });

  const subscription = await page.request.get(`${apiOf(organization.id)}/subscription`);
  const { plan, period } = await subscription.json();
  expect(plan).toBe('PRO');
  expect(period.startsAt).toBe(confirmed.confirmedAt);
  expect(Date.parse(period.endsAt) - Date.parse(period.startsAt)).toBe(
    PLANS.PRO.periodInDays * 24 * 60 * 60 * 1000,
  );

  const console = watchConsole(page);
  await page.goto(`/plan?organization=${organization.id}`);
  await expect(page.getByRole('region', { name: 'Plano em vigor' })).toContainText('PRO');
  await expect(
    page.getByRole('region', { name: 'Consumo' }).locator('.nx-stats__value'),
  ).toHaveText([String(PLANS.PRO.activeProjectLimit), '0', String(PLANS.PRO.activeProjectLimit)]);
  await expect(page.getByRole('region', { name: 'FREE e PRO' })).toContainText(
    'Uma nova contratação só é possível depois do fim do período.',
  );
  console.expectClean();

  const another = await buy(page, randomUUID());
  expect(another.status()).toBe(409);
  expect((await another.json()).code).toBe('payment.plan_already_in_force');
});

test('an administrator learns that the plan changed, and nothing about the payment', async ({
  page,
  browser,
}) => {
  test.skip(!payment, NEEDS_PURCHASE);
  await signIn(page, BRUNO);
  await changeMemberRole(page, organization.id, carlaId, 'ADMIN');
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);

    const purchase = await buy(carla, randomUUID());
    expect(purchase.status()).toBe(403);
    const read = await carla.request.get(`${apiOf(organization.id)}/payments/${payment.id}`);
    expect(read.status()).toBe(403);
    const history = await carla.request.get(`${apiOf(organization.id)}/payments`);
    expect(history.status()).toBe(403);

    const trail = await carla.request.get(`${apiOf(organization.id)}/audit?limit=100`);
    expect(trail.status(), await trail.text()).toBe(200);
    const events = (await trail.json()).items;
    // A trilha responde a ela: a mudança do próprio papel está lá.
    expect(events.map(({ action }) => action)).toContain('membership.role_changed');
    // Ninguém da organização ativou o plano: foi a aplicação.
    const activated = events.find(({ action }) => action === 'subscription.activated');
    expect(activated?.actor.kind).toBe('SYSTEM');
    expect(events.filter(({ resourceType }) => resourceType === 'payment')).toEqual([]);
    expect(JSON.stringify(events)).not.toContain(payment.id);
  } finally {
    await carlas.close();
    await changeMemberRole(page, organization.id, carlaId, 'MEMBER');
  }
});
