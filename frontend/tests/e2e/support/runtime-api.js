/**
 * Calls to the real API made by a runtime scenario on behalf of the person signed in on a page.
 *
 * They set a scenario up through the contract when no screen does it yet (issuing an invitation
 * belongs to the members screen, which is not built) or when the screen is not what the scenario
 * is about. They go out with the cookies of the page's browser, as a request of the page would,
 * and carry the CSRF token the application issued to it: nothing here bypasses a control.
 */
import { randomUUID } from 'node:crypto';
import { expect } from '@playwright/test';

const API = '/app/api/v1';

/**
 * The header that proves a change comes from a page of the application.
 *
 * @param {import('@playwright/test').Page} page a page of a signed-in browser
 * @returns {Promise<Record<string, string>>} the CSRF header, with the token of this browser
 */
export async function csrfHeader(page) {
  const token = async () =>
    (await page.context().cookies()).find(({ name }) => name === 'XSRF-TOKEN')?.value;
  if (!(await token())) {
    // The application issues the token with the answer of the session read.
    await page.request.get(`${API}/session`);
  }
  const value = await token();
  expect(value, 'the application issues the CSRF token to a signed-in browser').toBeTruthy();
  return { 'X-XSRF-TOKEN': decodeURIComponent(value ?? '') };
}

/**
 * The organizations of the person signed in on the page.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<Array<{ id: string, name: string, slug: string, status: string, role: string }>>}
 */
export async function listOrganizations(page) {
  const answer = await page.request.get(`${API}/organizations`);
  expect(answer.status()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Creates an organization owned by the person signed in on the page.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ name: string, slug: string }} organization
 * @returns {Promise<{ id: string, name: string, slug: string }>} the organization created
 */
export async function createOrganization(page, organization) {
  const answer = await page.request.post(`${API}/organizations`, {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': randomUUID() },
    data: organization,
  });
  expect(answer.status(), await answer.text()).toBe(201);
  return answer.json();
}

/**
 * Issues an invitation, as an owner or administrator of the organization.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who may invite
 * @param {string} tenantId the organization
 * @param {{ email: string, role: string }} invitation whom, and with which role
 * @returns {Promise<string>} the token of the invitation, which the application shows only once
 */
export async function issueInvitation(page, tenantId, invitation) {
  const answer = await page.request.post(`${API}/organizations/${tenantId}/invitations`, {
    headers: await csrfHeader(page),
    data: invitation,
  });
  expect(answer.status(), await answer.text()).toBe(201);
  return (await answer.json()).token;
}
