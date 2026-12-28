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
 * Gives a member another role, as an owner or administrator of the organization.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who may change roles
 * @param {string} tenantId the organization
 * @param {string} identityId the member
 * @param {'ADMIN' | 'MANAGER' | 'MEMBER' | 'VIEWER'} role the new role
 * @returns {Promise<void>}
 */
export async function changeMemberRole(page, tenantId, identityId, role) {
  const answer = await page.request.patch(
    `${API}/organizations/${tenantId}/members/${identityId}`,
    { headers: await csrfHeader(page), data: { role } },
  );
  expect(answer.status(), await answer.text()).toBe(200);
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
 * The projects of an organization that the person signed in on the page is answered.
 *
 * @param {import('@playwright/test').Page} page a page signed in as a member of the organization
 * @param {string} tenantId the organization
 * @returns {Promise<Array<{ id: string, name: string, status: 'ACTIVE' | 'ARCHIVED' }>>} the first
 *   page of the list, newest first: every active project of a laboratory organization is in it,
 *   because the plan allows five of them and they are the newest
 */
export async function listProjects(page, tenantId) {
  const answer = await page.request.get(`${API}/organizations/${tenantId}/projects?limit=100`);
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Creates a project, as somebody who may create projects in the organization.
 *
 * @param {import('@playwright/test').Page} page a page signed in as that person
 * @param {string} tenantId the organization
 * @param {{ name: string, description?: string }} project what to create
 * @returns {Promise<{ id: string, name: string, status: string }>} the project created
 */
export async function createProject(page, tenantId, project) {
  const answer = await page.request.post(`${API}/organizations/${tenantId}/projects`, {
    headers: await csrfHeader(page),
    data: project,
  });
  expect(answer.status(), await answer.text()).toBe(201);
  return answer.json();
}

/**
 * Reads a project with the version the application has of it.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who reads the project
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @returns {Promise<{ status: number, etag: string | undefined, project: any }>} the status of
 *   the answer, the version tag and the body; the caller decides what it expects
 */
export async function readProject(page, tenantId, projectId) {
  const answer = await page.request.get(`${API}/organizations/${tenantId}/projects/${projectId}`);
  return {
    status: answer.status(),
    etag: answer.headers().etag,
    project: await answer.json(),
  };
}

/**
 * Adds a member of the organization to a project, as somebody who may manage its participants.
 *
 * @param {import('@playwright/test').Page} page a page signed in as that person
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @param {string} identityId the member
 * @returns {Promise<void>}
 */
export async function addParticipant(page, tenantId, projectId, identityId) {
  const answer = await page.request.put(
    `${API}/organizations/${tenantId}/projects/${projectId}/members/${identityId}`,
    { headers: await csrfHeader(page) },
  );
  expect(answer.status(), await answer.text()).toBe(204);
}

/**
 * The tasks of a project, as the application lists them, newest first.
 *
 * @param {import('@playwright/test').Page} page a page signed in as somebody who reads the project
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @returns {Promise<Array<Record<string, any>>>} the first page of the list, which is all a
 *   project of a scenario has
 */
export async function listTasks(page, tenantId, projectId) {
  const answer = await page.request.get(
    `${API}/organizations/${tenantId}/projects/${projectId}/tasks?limit=100`,
  );
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Creates a task, as somebody who may manage the tasks of the project.
 *
 * @param {import('@playwright/test').Page} page a page signed in as that person
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @param {{ title: string, description?: string, assigneeId?: string, dueDate?: string }} task
 * @returns {Promise<Record<string, any>>} the task created
 */
export async function createTask(page, tenantId, projectId, task) {
  const answer = await page.request.post(
    `${API}/organizations/${tenantId}/projects/${projectId}/tasks`,
    { headers: await csrfHeader(page), data: task },
  );
  expect(answer.status(), await answer.text()).toBe(201);
  return answer.json();
}

/**
 * Asks for a change of a task on the version the application has of it at this moment.
 *
 * @param {import('@playwright/test').Page} page a page signed in as whoever asks
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @param {string} taskId the task
 * @param {Record<string, unknown>} changes the fields to change
 * @returns {Promise<{ status: number, body: any }>} the answer; the caller decides what it expects
 */
export async function changeTask(page, tenantId, projectId, taskId, changes) {
  const address = `${API}/organizations/${tenantId}/projects/${projectId}/tasks/${taskId}`;
  const current = await page.request.get(address);
  expect(current.status(), await current.text()).toBe(200);
  const answer = await page.request.patch(address, {
    headers: { ...(await csrfHeader(page)), 'If-Match': current.headers().etag ?? '' },
    data: changes,
  });
  return { status: answer.status(), body: await answer.json() };
}

/**
 * Archives a project on the version the application has of it, as somebody who may archive it.
 *
 * A project is never deleted, and an archived one does not count in the plan: this is how a run
 * gives back the slots it used.
 *
 * @param {import('@playwright/test').Page} page a page signed in as that person
 * @param {string} tenantId the organization
 * @param {string} projectId the project
 * @returns {Promise<void>}
 */
export async function archiveProject(page, tenantId, projectId) {
  const { status, etag } = await readProject(page, tenantId, projectId);
  expect(status).toBe(200);
  const answer = await page.request.delete(
    `${API}/organizations/${tenantId}/projects/${projectId}`,
    { headers: { ...(await csrfHeader(page)), 'If-Match': etag ?? '' } },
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
