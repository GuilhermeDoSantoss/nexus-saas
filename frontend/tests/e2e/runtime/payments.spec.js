/**
 * The purchase of a plan, end to end, against the real application with the real identity
 * provider and the simulated payment provider of the laboratory: an owner starts a purchase and
 * finds it again, nobody else sees it, and the plan does not change before a confirmation.
 *
 * There is no page for this yet: the scenarios speak the contract with the session of a signed-in
 * browser, as the checkout page will. No money moves, and nothing here claims that the real
 * provider would answer the same.
 *
 * Preconditions and data: the ones of ./overview.spec.js. The open purchase stays in the
 * organization, and a later run finds the same one, which is the rule of the product. A person may
 * start five purchases and then one every three minutes: a run that finds that limit spent is
 * reported as skipped.
 */
import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';
import { changeMemberRole, csrfHeader } from '../support/runtime-api.js';
import { LIMIT_SPENT, laboratory, withCarlaAsMember } from '../support/runtime-laboratory.js';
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
  organization = (await laboratory(page, RUN)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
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
});

test('the purchase is read again at its address, and the plan is still FREE', async ({ page }) => {
  test.skip(!payment, NEEDS_PURCHASE);
  await signIn(page, BRUNO);

  const read = await page.request.get(`${apiOf(organization.id)}/payments/${payment.id}`);
  expect(read.status(), await read.text()).toBe(200);
  expect(await read.json()).toEqual(payment);

  const subscription = await page.request.get(`${apiOf(organization.id)}/subscription`);
  expect((await subscription.json()).plan).toBe('FREE');
});

test('an administrator neither buys, nor reads the purchase, nor learns of it in the audit trail', async ({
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

    const trail = await carla.request.get(`${apiOf(organization.id)}/audit?limit=100`);
    expect(trail.status(), await trail.text()).toBe(200);
    const events = (await trail.json()).items;
    // The trail does answer her: the change of her own role is in it.
    expect(events.map(({ action }) => action)).toContain('membership.role_changed');
    expect(events.filter(({ resourceType }) => resourceType === 'payment')).toEqual([]);
    expect(JSON.stringify(events)).not.toContain(payment.id);
  } finally {
    await carlas.close();
    await changeMemberRole(page, organization.id, carlaId, 'MEMBER');
  }
});
