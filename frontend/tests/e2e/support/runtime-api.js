/**
 * Calls to the real API made by a runtime scenario on behalf of the person signed in on a page.
 *
 * They set a scenario up, or put the environment back as a run found it, through the contract
 * when the screen that does the same is not what the scenario is about. They go out with the
 * cookies of the page's browser, as a request of the page would, and carry the CSRF token the
 * application issued to it: nothing here bypasses a control.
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
 * Creates an organization owned by the person signed in on the page, unless the creation limit of
 * that person is spent.
 *
 * The limit is a production value that no test relaxes. A scenario that needs an organization and
 * finds the limit spent is reported as skipped, never as failed and never as passed.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ name: string, slug: string }} organization
 * @returns {Promise<{ id: string, name: string, slug: string } | null>} the organization created,
 *   or null when the application refused the creation with `429 request.rate_limited`
 */
export async function createOrganizationWithinLimit(page, organization) {
  const answer = await page.request.post(`${API}/organizations`, {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': randomUUID() },
    data: organization,
  });
  if (answer.status() === 429) {
    expect((await answer.json()).code).toBe('request.rate_limited');
    return null;
  }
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

/**
 * The members of an organization in one situation, as the application lists them.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who reads members
 * @param {string} tenantId the organization
 * @param {'ACTIVE' | 'REVOKED'} [status] the situation; the members in force when omitted
 * @returns {Promise<Array<{ identityId: string, displayName: string | null, role: string, status: string }>>}
 *   the first page of the list, which is all a laboratory organization has
 */
export async function listMembers(page, tenantId, status = 'ACTIVE') {
  const answer = await page.request.get(
    `${API}/organizations/${tenantId}/members?status=${status}&limit=100`,
  );
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Removes a member, as an owner or administrator of the organization.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who may remove
 * @param {string} tenantId the organization
 * @param {string} identityId the member
 * @returns {Promise<void>}
 */
export async function removeMember(page, tenantId, identityId) {
  const answer = await page.request.delete(
    `${API}/organizations/${tenantId}/members/${identityId}`,
    { headers: await csrfHeader(page) },
  );
  expect(answer.status(), await answer.text()).toBe(204);
}

/**
 * The invitations of an organization, as the application lists them.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who may invite
 * @param {string} tenantId the organization
 * @returns {Promise<Array<{ id: string, email: string, role: string, status: string }>>} the first
 *   page of the list, newest first
 */
export async function listInvitations(page, tenantId) {
  const answer = await page.request.get(`${API}/organizations/${tenantId}/invitations?limit=100`);
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Revokes a pending invitation, as an owner or administrator of the organization.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who may revoke
 * @param {string} tenantId the organization
 * @param {string} invitationId the invitation
 * @returns {Promise<void>}
 */
export async function revokeInvitation(page, tenantId, invitationId) {
  const answer = await page.request.delete(
    `${API}/organizations/${tenantId}/invitations/${invitationId}`,
    { headers: await csrfHeader(page) },
  );
  expect(answer.status(), await answer.text()).toBe(204);
}
