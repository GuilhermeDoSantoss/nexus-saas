/**
 * The members and invitations of an organization, end to end, on the built interface served by
 * the real application with the real identity provider: an owner invites a person on the members
 * page and receives the link once, the person accepts it with her own account, the owner changes
 * her role and removes her, and a pending invitation is revoked. Nothing is simulated.
 *
 * The other projects prove what the page does with each answer; these scenarios prove that the
 * page and the application agree: the invitation the form sends is the one the application
 * issues, the link the page builds is the one the invitation page accepts, each role is offered
 * what the application then allows, and what the page says a change brings is what happens to the
 * other person's access.
 *
 * Preconditions: the environment is up and NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js).
 *
 * Data: one organization owned by Ana, created by the first run on an environment and found again
 * by its identifier prefix on later runs, so a run does not spend the limit of creations the
 * application allows a person. Every run leaves it as it should find it: Carla removed, Bruno
 * never a member and no invitation pending. A run that was interrupted is put right by the next
 * one, through the contract, before the first scenario. That limit is a production value this file
 * does not relax: a first run that finds it spent reports every scenario as skipped, never as
 * passed.
 *
 * The scenarios run in order and share what the first ones produce, as the story does.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  createOrganizationWithinLimit,
  listInvitations,
  listMembers,
  listOrganizations,
  removeMember,
  revokeInvitation,
} from '../support/runtime-api.js';
import { ANA, BRUNO, CARLA, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

/** The identifier prefix of the organization these scenarios use, on every run. */
const LABORATORY_SLUG = 'laboratorio-de-membros-';

/** @type {{ id: string, name: string } | undefined} the organization of these scenarios */
let organization;

/** @type {string | undefined} the link of the invitation issued to Carla in this run */
let link;

const NEEDS_ORGANIZATION = 'Needs the organization prepared by the first scenario of this run.';
const LIMIT_SPENT =
  'No organization of an earlier run exists, and the creation limit of this person is spent.';
const NEEDS_MEMBER = 'Needs Carla as a member, which the acceptance scenario of this run produces.';

const members = (id) => `/members?organization=${id}`;
const activeMembers = (page) => page.getByRole('list', { name: 'Membros ativos' });
const invitationList = (page) => page.getByRole('list', { name: 'Convites' });
const entry = (list, text) => list.getByRole('listitem').filter({ hasText: text });

/**
 * The invitation of this run for an address. The invitations of earlier runs stay in the list,
 * which is ordered newest first, so the one of this run is the first for its address.
 */
const newestInvitation = (page, email) => entry(invitationList(page), email).first();
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/**
 * The organization of these scenarios: the one a previous run created, or a new one.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Ana
 * @returns {Promise<{ id: string, name: string } | null>} null when there is none and the
 *   application does not let this person create one now
 */
async function laboratory(page) {
  const existing = (await listOrganizations(page)).find(
    ({ slug, role, status }) =>
      slug.startsWith(LABORATORY_SLUG) && role === 'OWNER' && status === 'ACTIVE',
  );
  return (
    existing ??
    createOrganizationWithinLimit(page, {
      name: 'Laboratório de Membros',
      slug: `${LABORATORY_SLUG}${RUN}`,
    })
  );
}

/**
 * Puts the organization as a run should find it: Ana alone, and no invitation pending.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Ana
 * @param {string} tenantId the organization
 * @returns {Promise<void>}
 */
async function leaveAsFound(page, tenantId) {
  for (const member of await listMembers(page, tenantId)) {
    if (member.displayName !== ANA.name) {
      await removeMember(page, tenantId, member.identityId);
    }
  }
  for (const invitation of await listInvitations(page, tenantId)) {
    if (invitation.status === 'PENDING') {
      await revokeInvitation(page, tenantId, invitation.id);
    }
  }
}

/**
 * Creates an invitation on the page and returns the link the page shows for it.
 *
 * @param {import('@playwright/test').Page} page the members page, as somebody who may invite
 * @param {{ email: string, role: string }} invitation whom, and the label of the role
 * @returns {Promise<string>} the link, read from the only place it is ever shown
 */
async function inviteOnThePage(page, { email, role }) {
  await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
  await dialog(page).getByLabel('E-mail da pessoa').fill(email);
  await dialog(page).getByRole('radio', { name: role }).check();
  await dialog(page).getByRole('button', { name: 'Criar convite' }).click();
  await expect(dialog(page)).toHaveAccessibleName('Convite criado');
  return dialog(page).getByLabel('Link do convite').inputValue();
}

test('an owner invites a person on the members page and receives the link once', async ({
  page,
  baseURL,
}) => {
  await signIn(page);
  organization = (await laboratory(page)) ?? undefined;
  test.skip(!organization, LIMIT_SPENT);
  await leaveAsFound(page, organization.id);
  const console = watchConsole(page);
  /** @type {string[]} the address of everything this page asks for */
  const asked = [];
  page.on('request', (request) => asked.push(request.url()));
  /** @type {import('@playwright/test').Request[]} */
  const creations = [];
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/invitations')) {
      creations.push(request);
    }
  });

  // The page is delivered by the application, under the policy of every other page.
  const answer = await page.goto(members(organization.id));
  expect(answer?.status()).toBe(200);
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Membros');
  await expect(page).toHaveTitle(`Membros · ${organization.name} · Nexus`);

  // Ana is alone in it, as its owner, and nobody was invited.
  await expect(activeMembers(page).getByRole('listitem')).toHaveCount(1);
  const own = entry(activeMembers(page), ANA.name);
  await expect(own).toContainText('Você');
  await expect(own).toContainText('Proprietário');
  await expect(page.getByRole('region', { name: 'Convites' })).toBeVisible();
  await expectAccessible(page);

  link = await inviteOnThePage(page, { email: CARLA.email, role: 'Gestor' });

  // The link is the address of the invitation page of this application, with a token in the
  // fragment, and what the form sent is what was typed and chosen.
  const origin = new URL(baseURL ?? '').origin;
  expect(link.startsWith(`${origin}/invitation#token=`)).toBe(true);
  const token = link.slice(link.indexOf('#token=') + '#token='.length);
  expect(token).toMatch(/^[A-Za-z0-9_-]{43}$/);
  expect(creations).toHaveLength(1);
  expect(creations[0].postDataJSON()).toEqual({ email: CARLA.email, role: 'MANAGER' });
  await expect(dialog(page)).toContainText(`precisa entrar no Nexus com o e-mail ${CARLA.email}`);
  await expectAccessible(page);

  await dialog(page).getByRole('button', { name: 'Já copiei o link' }).click();
  await expect(page.locator('.modal')).toHaveCount(0);

  // Listed as pending, issued by her, and the token is kept nowhere: not in the page, not in
  // the browser's storage, and in no address the page asked for.
  const pending = newestInvitation(page, CARLA.email);
  await expect(pending).toContainText('Gestor');
  await expect(pending).toContainText('Pendente');
  await expect(pending).toContainText('por você');
  expect(await page.content()).not.toContain(token);
  expect(await page.evaluate(() => window.localStorage.length + window.sessionStorage.length)).toBe(
    0,
  );
  expect(asked.filter((url) => url.includes(token))).toEqual([]);
  console.expectClean();

  // Loaded again, the invitation is there and its link is not.
  await page.reload();
  await expect(newestInvitation(page, CARLA.email)).toContainText('Pendente');
  expect(await page.content()).not.toContain(token);

  // A second invitation to the same address is refused by the application, and the page points
  // at the field.
  await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
  await dialog(page).getByLabel('E-mail da pessoa').fill(CARLA.email);
  await dialog(page).getByRole('button', { name: 'Criar convite' }).click();
  await expect(dialog(page).getByLabel('E-mail da pessoa')).toHaveAttribute('aria-invalid', 'true');
  await expect(dialog(page)).toContainText('Já existe um convite pendente para este e-mail.');
  await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
  await expect(
    invitationList(page).getByRole('listitem').filter({ hasText: 'Pendente' }),
  ).toHaveCount(1);
});

test('the only owner can neither give up the role nor leave the organization', async ({ page }) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page);
  await page.goto(members(organization.id));
  const own = entry(activeMembers(page), ANA.name);

  // The page offers both, because only the application knows who else owns the organization at
  // the moment of the change; the application refuses, and the page says why.
  await own.getByRole('button', { name: 'Alterar papel' }).click();
  await dialog(page).getByRole('radio', { name: 'Administrador' }).check();
  await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();
  await expect(dialog(page).getByRole('alert')).toContainText(
    'A organização precisa de uma pessoa proprietária',
  );
  await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
  await expect(page.locator('.modal')).toHaveCount(0);

  await entry(activeMembers(page), ANA.name)
    .getByRole('button', { name: 'Sair da organização' })
    .click();
  await dialog(page).getByRole('button', { name: 'Sair da organização' }).click();
  await expect(toast(page, 'A organização precisa de uma pessoa proprietária')).toBeVisible();

  // Nothing changed: she is still there, as its owner.
  await page.reload();
  await expect(entry(activeMembers(page), ANA.name)).toContainText('Proprietário');
  expect((await listOrganizations(page)).find(({ id }) => id === organization.id)?.role).toBe(
    'OWNER',
  );
});

test('the invited person accepts with her account and reads the members with the role she got', async ({
  page,
  browser,
}) => {
  test.skip(!organization || !link, 'Needs the invitation issued by the first scenario.');
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    // The link, exactly as the members page showed it to Ana.
    await carla.goto(link);
    await expect(carla.getByText(`Você entrou como ${CARLA.name}`)).toBeVisible();
    await carla.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(carla).toHaveURL(`/overview?organization=${organization.id}`);
    await expect(carla.getByRole('region', { name: 'Seu papel' })).toContainText('Gestor');

    // The navigation of the organization leads her to the members, which a gestor only reads.
    const console = watchConsole(carla);
    const asked = [];
    carla.on('request', (request) => asked.push(new URL(request.url()).pathname));
    await carla
      .getByRole('navigation', { name: 'Seções da organização' })
      .getByRole('link', { name: 'Membros' })
      .click();
    await expect(carla).toHaveURL(members(organization.id));
    await expect(activeMembers(carla).getByRole('listitem')).toHaveCount(2);
    await expect(entry(activeMembers(carla), CARLA.name)).toContainText('Gestor');
    await expect(entry(activeMembers(carla), CARLA.name)).toContainText('Você');
    await expect(entry(activeMembers(carla), ANA.name)).toContainText('Proprietário');
    await expect(carla.getByRole('main').getByRole('button')).toHaveCount(0);
    await expect(carla.getByRole('region', { name: 'Convites' })).toContainText(
      'Com o seu papel, você consulta a lista de membros.',
    );
    // The list she may not read was not asked for; had it been, the application would refuse.
    expect(asked.filter((path) => path.endsWith('/invitations'))).toEqual([]);
    await expectAccessible(carla);
    console.expectClean();
    const refused = await carla.request.get(
      `/app/api/v1/organizations/${organization.id}/invitations`,
    );
    expect(refused.status()).toBe(403);
  } finally {
    await carlas.close();
  }

  // Ana sees her among the members, and the invitation as accepted.
  await signIn(page);
  await page.goto(members(organization.id));
  await expect(entry(activeMembers(page), CARLA.name)).toContainText('Gestor');
  const accepted = newestInvitation(page, CARLA.email);
  await expect(accepted).toContainText('Aceito');
  await expect(accepted.getByRole('button')).toHaveCount(0);
});

test('the owner changes the role of a member, whose page follows what the new role reads', async ({
  page,
  browser,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page);
  test.skip(
    !(await listMembers(page, organization.id)).some(
      ({ displayName }) => displayName === CARLA.name,
    ),
    NEEDS_MEMBER,
  );
  const console = watchConsole(page);
  await page.goto(members(organization.id));

  await page.getByRole('button', { name: `Alterar papel de ${CARLA.name}` }).click();
  await expect(dialog(page).getByRole('radio', { name: 'Gestor' })).toBeChecked();
  await dialog(page).getByRole('radio', { name: 'Leitor' }).check();
  await expect(dialog(page).locator('.nx-consequences li')).toHaveCount(1);
  await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

  await expect(toast(page, 'Papel alterado')).toContainText(
    `${CARLA.name} agora tem o papel de Leitor.`,
  );
  await expect(entry(activeMembers(page), CARLA.name)).toContainText('Leitor');
  console.expectClean();

  // The role is in force at once: a leitor does not read the members, and the page says so
  // without asking the application for them.
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    const asked = [];
    carla.on('request', (request) => asked.push(new URL(request.url()).pathname));
    await carla.goto(members(organization.id));
    await expect(carla.getByRole('heading', { level: 1 })).toHaveText(
      'Seu papel não dá acesso aos membros',
    );
    await expect(carla.getByRole('main')).toContainText('Seu papel aqui é Leitor.');
    expect(asked.filter((path) => path.includes(`/organizations/${organization.id}/`))).toEqual([]);
    const refused = await carla.request.get(`/app/api/v1/organizations/${organization.id}/members`);
    expect(refused.status()).toBe(403);
  } finally {
    await carlas.close();
  }
});

test('the owner removes a member, who loses the organization at once', async ({
  page,
  browser,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page);
  test.skip(
    !(await listMembers(page, organization.id)).some(
      ({ displayName }) => displayName === CARLA.name,
    ),
    NEEDS_MEMBER,
  );
  const console = watchConsole(page);
  await page.goto(members(organization.id));

  await page.getByRole('button', { name: `Remover ${CARLA.name}` }).click();
  await expect(dialog(page)).toHaveAccessibleName(`Remover ${CARLA.name}?`);
  await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();

  await expect(toast(page, 'Pessoa removida')).toContainText(
    `${CARLA.name} não participa mais de ${organization.name}.`,
  );
  await expect(activeMembers(page).getByRole('listitem')).toHaveCount(1);
  await expect(entry(activeMembers(page), CARLA.name)).toHaveCount(0);
  await page.getByText('Removidos', { exact: true }).click();
  // Among the removed ones she is listed without her name, which the application answers only
  // for whoever participates in the organization, and the view says so.
  const removed = page.getByRole('list', { name: 'Membros removidos' });
  await expect(removed.getByRole('listitem')).toHaveCount(1);
  await expect(entry(removed, 'Pessoa removida (final ')).toContainText('Saiu em');
  await expect(entry(removed, 'Pessoa removida (final ')).toContainText('Leitor');
  await expect(removed).not.toContainText(CARLA.name);
  await expect(page.getByRole('main')).toContainText(
    'O Nexus deixa de exibir o nome de quem foi removido',
  );
  await expect(removed.getByRole('button')).toHaveCount(0);
  console.expectClean();

  // For her the organization is gone: it is not on her list, and its address looks like one
  // that names no organization.
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    expect((await listOrganizations(carla)).map(({ id }) => id)).not.toContain(organization.id);
    await carla.goto(members(organization.id));
    await expect(carla.getByRole('heading', { level: 1 })).toHaveText(
      'Não encontramos esta organização',
    );
    const refused = await carla.request.get(`/app/api/v1/organizations/${organization.id}/members`);
    expect(refused.status()).toBe(404);
  } finally {
    await carlas.close();
  }
});

test('a pending invitation is revoked on the page and its link stops working', async ({
  page,
  browser,
}) => {
  test.skip(!organization, NEEDS_ORGANIZATION);
  await signIn(page);
  await page.goto(members(organization.id));
  const console = watchConsole(page);

  // Issued to somebody who can sign in, with the address the invitation names. The application
  // checks who is accepting before it checks the state of the invitation, so a link opened by
  // anybody else is refused as "not yours" whether it was revoked or not, and would prove
  // nothing about the revocation.
  const revokedLink = await inviteOnThePage(page, { email: BRUNO.email, role: 'Membro' });
  await dialog(page).getByRole('button', { name: 'Já copiei o link' }).click();
  await expect(page.locator('.modal')).toHaveCount(0);
  await page.getByRole('button', { name: `Revogar o convite de ${BRUNO.email}` }).click();
  await expect(dialog(page)).toHaveAccessibleName('Revogar este convite?');
  await dialog(page).getByRole('button', { name: 'Revogar convite' }).click();

  await expect(toast(page, 'Convite revogado')).toBeVisible();
  const revoked = newestInvitation(page, BRUNO.email);
  await expect(revoked).toContainText('Revogado');
  await expect(revoked.getByRole('button')).toHaveCount(0);
  console.expectClean();

  // The person it was issued to opens the link: the application answers that the invitation is
  // no longer pending, the page says so, and he joins nothing.
  const brunos = await browser.newContext();
  try {
    const bruno = await brunos.newPage();
    await signIn(bruno, BRUNO);
    await bruno.goto(revokedLink);
    await expect(bruno.getByText(`Você entrou como ${BRUNO.name}`)).toBeVisible();
    const answered = bruno.waitForResponse(
      (response) =>
        response.request().method() === 'POST' && response.url().includes('/invitations/'),
    );
    await bruno.getByRole('button', { name: 'Aceitar convite' }).click();
    const answer = await answered;
    expect(answer.status()).toBe(409);
    expect((await answer.json()).code).toBe('invitation.not_pending');
    await expect(bruno.getByRole('alert')).toContainText('Este convite não está mais disponível');
    await expect(bruno.getByRole('button', { name: 'Aceitar convite' })).toHaveCount(0);
    expect((await listOrganizations(bruno)).map(({ id }) => id)).not.toContain(organization.id);
  } finally {
    await brunos.close();
  }
});
