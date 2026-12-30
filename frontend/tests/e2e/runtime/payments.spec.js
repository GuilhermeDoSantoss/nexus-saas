/**
 * The purchase of a plan, end to end, against the real application with the real identity
 * provider and the simulated payment provider of the laboratory: an owner starts a purchase, the
 * application finds out by itself that it was paid, the plan becomes PRO on the page that shows
 * it, and nobody but an owner sees the payment.
 *
 * There is no checkout page yet: the purchase speaks the contract with the session of a signed-in
 * browser, as that page will. No money moves, and nothing here claims that the real provider would
 * answer the same.
 *
 * Preconditions: the ones of ./overview.spec.js. Data: an organization of its own on every run,
 * because the paid plan lasts thirty days and cannot be bought twice meanwhile, and because the
 * organization that the other files share has to stay on FREE. That spends one of the creations
 * that the application allows to Bruno, and one of his purchases: a run that finds either limit
 * spent is reported as skipped.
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

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

const NEEDS_PURCHASE = 'Needs the purchase started by the first scenario of this run.';

/** @type {{ id: string } | undefined} the organization of these scenarios */
let organization;

/** @type {string | undefined} Carla in the application */
let carlaId;

/** @type {Record<string, any> | undefined} the purchase of these scenarios */
let payment;

const apiOf = (id) => `/app/api/v1/organizations/${id}`;

/** Asks for the PRO plan by Pix; the caller decides what it expects. */
async function buy(page, key) {
  return page.request.post(`${apiOf(organization.id)}/payments`, {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': key },
    // The amount is not a field of the contract: the server charges the price of its catalog.
    data: { plan: 'PRO', method: 'PIX', amountCents: 1 },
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

  // Nobody has asked the provider yet: the purchase alone changes no plan.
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

  // Reading never confirms: it only makes the routine of the application ask sooner. The routine
  // runs every ten seconds, and without anybody reading it would ask a minute after the purchase.
  await expect
    .poll(async () => (await read()).status, { timeout: 40_000, intervals: [2_000] })
    .toBe('CONFIRMED');
  const confirmed = await read();
  expect(confirmed).toMatchObject({ id: payment.id, amountCents: 4990, pixCode: null });

  // The same purchase in the history, which has no field for a code that pays.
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
    // The trail does answer her: the change of her own role is in it.
    expect(events.map(({ action }) => action)).toContain('membership.role_changed');
    // Nobody of the organization activated the plan: the application did.
    const activated = events.find(({ action }) => action === 'subscription.activated');
    expect(activated?.actor.kind).toBe('SYSTEM');
    expect(events.filter(({ resourceType }) => resourceType === 'payment')).toEqual([]);
    expect(JSON.stringify(events)).not.toContain(payment.id);
  } finally {
    await carlas.close();
    await changeMemberRole(page, organization.id, carlaId, 'MEMBER');
  }
});
