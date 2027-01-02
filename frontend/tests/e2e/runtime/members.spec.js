/**
 * Os membros e os convites de uma organização, de ponta a ponta, na interface construída e servida
 * pela aplicação real com o provedor de identidade real: uma proprietária convida uma pessoa na
 * página de membros e recebe o link uma vez, a pessoa o aceita com a própria conta, a proprietária
 * muda o papel dela e a remove, e um convite pendente é revogado. Nada é simulado.
 *
 * Os outros projetos provam o que a página faz com cada resposta; estes cenários provam que a
 * página e a aplicação concordam: o convite que o formulário envia é o que a aplicação emite, o
 * link que a página monta é o que a página do convite aceita, a cada papel se oferece o que a
 * aplicação depois permite, e o que a página diz que uma mudança traz é o que acontece com o acesso
 * da outra pessoa.
 *
 * Pré-condições: o ambiente está no ar e NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js).
 *
 * Dados: uma organização da Ana, criada pela primeira execução em um ambiente e reencontrada pelo
 * prefixo do identificador nas seguintes, e assim uma execução não gasta o limite de criações que a
 * aplicação permite a uma pessoa. Toda execução a deixa como deve encontrá-la: a Carla removida, o
 * Bruno nunca membro e nenhum convite pendente. Uma execução interrompida é consertada pela
 * seguinte, pelo contrato, antes do primeiro cenário. Aquele limite é um valor de produção que este
 * arquivo não afrouxa: uma primeira execução que o encontra gasto informa todos os cenários como
 * pulados, nunca como aprovados.
 *
 * Os cenários rodam em ordem e compartilham o que os primeiros produzem, como faz a história.
 */
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import { pressToClose } from '../support/dialogs.js';
import {
  createOrganizationWithinLimit,
  listInvitations,
  listMembers,
  listOrganizations,
  removeMember,
  revokeInvitation,
} from '../support/runtime-api.js';
import { ANA, BRUNO, CARLA, signIn } from '../support/sign-in.js';
import { expect, test } from '../support/test.js';

test.describe.configure({ mode: 'serial' });

/** O que distingue os dados desta execução dos dados de todas as outras. */
const RUN = Date.now().toString(36);

/** O prefixo do identificador da organização que estes cenários usam, em toda execução. */
const LABORATORY_SLUG = 'laboratorio-de-membros-';

/** @type {{ id: string, name: string } | undefined} a organização destes cenários */
let organization;

/** @type {string | undefined} o link do convite emitido para a Carla nesta execução */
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
 * O convite desta execução para um endereço. Os convites de execuções anteriores ficam na lista,
 * que vem com os mais novos primeiro, então o desta execução é o primeiro do endereço dele.
 */
const newestInvitation = (page, email) => entry(invitationList(page), email).first();
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/**
 * A organização destes cenários: a que uma execução anterior criou, ou uma nova.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como a Ana
 * @returns {Promise<{ id: string, name: string } | null>} null quando não há nenhuma e a aplicação
 *   não deixa esta pessoa criar uma agora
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
 * Deixa a organização como uma execução deve encontrá-la: a Ana sozinha, e nenhum convite pendente.
 *
 * @param {import('@playwright/test').Page} page uma página conectada como a Ana
 * @param {string} tenantId a organização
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
 * Cria um convite na página e devolve o link que ela mostra para ele.
 *
 * @param {import('@playwright/test').Page} page a página de membros, como alguém que pode convidar
 * @param {{ email: string, role: string }} invitation quem, e o rótulo do papel
 * @returns {Promise<string>} o link, lido do único lugar em que ele é mostrado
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
  /** @type {string[]} o endereço de tudo o que esta página pede */
  const asked = [];
  page.on('request', (request) => asked.push(request.url()));
  /** @type {import('@playwright/test').Request[]} */
  const creations = [];
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/invitations')) {
      creations.push(request);
    }
  });

  // A página é entregue pela aplicação, sob a política das demais páginas.
  const answer = await page.goto(members(organization.id));
  expect(answer?.status()).toBe(200);
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Membros');
  await expect(page).toHaveTitle(`Membros · ${organization.name} · Nexus`);

  // A Ana está sozinha nela, como proprietária, e ninguém foi convidado.
  await expect(activeMembers(page).getByRole('listitem')).toHaveCount(1);
  const own = entry(activeMembers(page), ANA.name);
  await expect(own).toContainText('Você');
  await expect(own).toContainText('Proprietário');
  await expect(page.getByRole('region', { name: 'Convites' })).toBeVisible();
  await expectAccessible(page);

  link = await inviteOnThePage(page, { email: CARLA.email, role: 'Gestor' });

  // O link é o endereço da página do convite desta aplicação, com um token no fragmento, e o que o
  // formulário enviou é o que foi digitado e escolhido.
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

  // Listado como pendente, emitido por ela, e o token não fica em lugar nenhum: nem na página, nem
  // no armazenamento do navegador, nem em nenhum endereço que a página pediu.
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

  // Carregada de novo, o convite está lá e o link dele não.
  await page.reload();
  await expect(newestInvitation(page, CARLA.email)).toContainText('Pendente');
  expect(await page.content()).not.toContain(token);

  // Um segundo convite para o mesmo endereço é recusado pela aplicação, e a página aponta o campo.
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

  // A página oferece os dois, porque só a aplicação sabe quem mais é dono da organização no momento
  // da mudança; a aplicação recusa, e a página diz por quê.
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
  await pressToClose(dialog(page), 'Sair da organização');
  await expect(toast(page, 'A organização precisa de uma pessoa proprietária')).toBeVisible();

  // Nada mudou: ela continua lá, como proprietária.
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
    // O link, exatamente como a página de membros o mostrou à Ana.
    await carla.goto(link);
    await expect(carla.getByText(`Você entrou como ${CARLA.name}`)).toBeVisible();
    await carla.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(carla).toHaveURL(`/overview?organization=${organization.id}`);
    await expect(carla.getByRole('region', { name: 'Seu papel' })).toContainText('Gestor');

    // A navegação da organização a leva aos membros, que um gestor só lê.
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
    // A lista que ela não pode ler não foi pedida; se fosse, a aplicação recusaria.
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

  // A Ana a vê entre os membros, e o convite como aceito.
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

  // O papel vale na hora: um leitor não lê os membros, e a página diz isso sem pedi-los à
  // aplicação.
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
  await pressToClose(dialog(page), 'Remover da organização');

  await expect(toast(page, 'Pessoa removida')).toContainText(
    `${CARLA.name} não participa mais de ${organization.name}.`,
  );
  await expect(activeMembers(page).getByRole('listitem')).toHaveCount(1);
  await expect(entry(activeMembers(page), CARLA.name)).toHaveCount(0);
  await page.getByText('Removidos', { exact: true }).click();
  // Entre os removidos ela é listada sem o nome, que a aplicação só responde de quem participa da
  // organização, e a tela diz isso.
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

  // Para ela a organização acabou: não está na lista dela, e o endereço parece um que não nomeia
  // organização nenhuma.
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

  // Emitido para alguém que pode entrar, com o endereço que o convite nomeia. A aplicação confere
  // quem está aceitando antes de conferir a situação do convite, então um link aberto por qualquer
  // outra pessoa é recusado como "não é seu", revogado ou não, e não provaria nada sobre a
  // revogação.
  const revokedLink = await inviteOnThePage(page, { email: BRUNO.email, role: 'Membro' });
  await dialog(page).getByRole('button', { name: 'Já copiei o link' }).click();
  await expect(page.locator('.modal')).toHaveCount(0);
  await page.getByRole('button', { name: `Revogar o convite de ${BRUNO.email}` }).click();
  await expect(dialog(page)).toHaveAccessibleName('Revogar este convite?');
  await pressToClose(dialog(page), 'Revogar convite');

  await expect(toast(page, 'Convite revogado')).toBeVisible();
  const revoked = newestInvitation(page, BRUNO.email);
  await expect(revoked).toContainText('Revogado');
  await expect(revoked.getByRole('button')).toHaveCount(0);
  console.expectClean();

  // A pessoa para quem ele foi emitido abre o link: a aplicação responde que o convite não está
  // mais pendente, a página diz isso, e ele não entra em nada.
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
