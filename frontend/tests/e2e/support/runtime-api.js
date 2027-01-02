/**
 * Chamadas à API real feitas por um cenário de runtime em nome da pessoa conectada em uma página.
 *
 * Elas preparam um cenário, ou devolvem o ambiente ao estado em que a execução o encontrou, pelo
 * contrato, quando a tela que faz o mesmo não é o assunto do cenário. Saem com os cookies do
 * navegador da página, como sairia uma requisição dela, e levam o token de CSRF que a aplicação
 * emitiu para ele: nada aqui contorna um controle.
 */
import { randomUUID } from 'node:crypto';
import { expect } from '@playwright/test';

const API = '/app/api/v1';

/**
 * O cabeçalho que prova que uma mudança vem de uma página da aplicação.
 *
 * @param {import('@playwright/test').Page} page uma página de um navegador conectado
 * @returns {Promise<Record<string, string>>} o cabeçalho de CSRF, com o token deste navegador
 */
export async function csrfHeader(page) {
  const token = async () =>
    (await page.context().cookies()).find(({ name }) => name === 'XSRF-TOKEN')?.value;
  if (!(await token())) {
    // A aplicação emite o token com a resposta da leitura da sessão.
    await page.request.get(`${API}/session`);
  }
  const value = await token();
  expect(value, 'the application issues the CSRF token to a signed-in browser').toBeTruthy();
  return { 'X-XSRF-TOKEN': decodeURIComponent(value ?? '') };
}

/**
 * As organizações da pessoa conectada na página.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<Array<{ id: string, name: string, slug: string, status: string, role: string
 *   }>>}
 */
export async function listOrganizations(page) {
  const answer = await page.request.get(`${API}/organizations`);
  expect(answer.status()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Cria uma organização da pessoa conectada na página, a menos que o limite de criações dessa pessoa
 * esteja gasto.
 *
 * O limite é um valor de produção que nenhum teste afrouxa. Um cenário que precisa de uma
 * organização e encontra o limite gasto é informado como pulado, nunca como reprovado nem como
 * aprovado.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ name: string, slug: string }} organization
 * @returns {Promise<{ id: string, name: string, slug: string } | null>} a organização criada, ou
 *   null quando a aplicação recusou a criação com `429 request.rate_limited`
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
 * Emite um convite, como proprietário ou administrador da organização.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que pode convidar
 * @param {string} tenantId a organização
 * @param {{ email: string, role: string }} invitation quem, e com que papel
 * @returns {Promise<string>} o token do convite, que a aplicação mostra uma vez só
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
 * Os membros de uma organização em uma situação, como a aplicação os lista.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que lê os membros
 * @param {string} tenantId a organização
 * @param {'ACTIVE' | 'REVOKED'} [status] a situação; sem ela, os membros em vigor
 * @returns {Promise<Array<{ identityId: string, displayName: string | null, role: string, status:
 *   string }>>} a primeira página da lista, que é tudo o que uma organização de laboratório tem
 */
export async function listMembers(page, tenantId, status = 'ACTIVE') {
  const answer = await page.request.get(
    `${API}/organizations/${tenantId}/members?status=${status}&limit=100`,
  );
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Dá outro papel a um membro, como proprietário ou administrador da organização.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que pode mudar
 *   papéis
 * @param {string} tenantId a organização
 * @param {string} identityId o membro
 * @param {'ADMIN' | 'MANAGER' | 'MEMBER' | 'VIEWER'} role o novo papel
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
 * Remove um membro, como proprietário ou administrador da organização.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que pode remover
 * @param {string} tenantId a organização
 * @param {string} identityId o membro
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
 * Os projetos de uma organização que são respondidos à pessoa conectada na página.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como membro da organização
 * @param {string} tenantId a organização
 * @returns {Promise<Array<{ id: string, name: string, status: 'ACTIVE' | 'ARCHIVED' }>>} a primeira
 *   página da lista, os mais novos primeiro: todo projeto ativo de uma organização de laboratório
 *   está nela, porque o plano permite cinco e eles são os mais novos
 */
export async function listProjects(page, tenantId) {
  const answer = await page.request.get(`${API}/organizations/${tenantId}/projects?limit=100`);
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Cria um projeto, como alguém que pode criar projetos na organização.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como essa pessoa
 * @param {string} tenantId a organização
 * @param {{ name: string, description?: string }} project o que criar
 * @returns {Promise<{ id: string, name: string, status: string }>} o projeto criado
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
 * Lê um projeto com a versão que a aplicação tem dele.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que lê o projeto
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
 * @returns {Promise<{ status: number, etag: string | undefined, project: any }>} a situação da
 *   resposta, a etiqueta da versão e o corpo; quem chama decide o que espera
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
 * Adiciona um membro da organização a um projeto, como alguém que pode administrar os
 * participantes.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como essa pessoa
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
 * @param {string} identityId o membro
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
 * As tarefas de um projeto, como a aplicação as lista, as mais novas primeiro.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que lê o projeto
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
 * @returns {Promise<Array<Record<string, any>>>} a primeira página da lista, que é tudo o que o
 *   projeto de um cenário tem
 */
export async function listTasks(page, tenantId, projectId) {
  const answer = await page.request.get(
    `${API}/organizations/${tenantId}/projects/${projectId}/tasks?limit=100`,
  );
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Cria uma tarefa, como alguém que pode administrar as tarefas do projeto.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como essa pessoa
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
 * @param {{ title: string, description?: string, assigneeId?: string, dueDate?: string }} task
 * @returns {Promise<Record<string, any>>} a tarefa criada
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
 * Pede uma mudança de uma tarefa sobre a versão que a aplicação tem dela neste momento.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como quem pede
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
 * @param {string} taskId a tarefa
 * @param {Record<string, unknown>} changes os campos a mudar
 * @returns {Promise<{ status: number, body: any }>} a resposta; quem chama decide o que espera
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
 * Arquiva um projeto sobre a versão que a aplicação tem dele, como alguém que pode arquivá-lo.
 *
 * Um projeto nunca é excluído, e um arquivado não conta no plano: é assim que uma execução devolve
 * as vagas que usou.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como essa pessoa
 * @param {string} tenantId a organização
 * @param {string} projectId o projeto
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
 * Os convites de uma organização, como a aplicação os lista.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que pode convidar
 * @param {string} tenantId a organização
 * @returns {Promise<Array<{ id: string, email: string, role: string, status: string }>>} a primeira
 *   página da lista, os mais novos primeiro
 */
export async function listInvitations(page, tenantId) {
  const answer = await page.request.get(`${API}/organizations/${tenantId}/invitations?limit=100`);
  expect(answer.status(), await answer.text()).toBe(200);
  return (await answer.json()).items;
}

/**
 * Revoga um convite pendente, como proprietário ou administrador da organização.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como alguém que pode revogar
 * @param {string} tenantId a organização
 * @param {string} invitationId o convite
 * @returns {Promise<void>}
 */
export async function revokeInvitation(page, tenantId, invitationId) {
  const answer = await page.request.delete(
    `${API}/organizations/${tenantId}/invitations/${invitationId}`,
    { headers: await csrfHeader(page) },
  );
  expect(answer.status(), await answer.text()).toBe(204);
}
