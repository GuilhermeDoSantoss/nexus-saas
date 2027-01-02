/**
 * O primeiro acesso de uma empresa, de ponta a ponta, na interface construída e servida pela
 * aplicação real com o provedor de identidade real: uma pessoa cria uma organização, outra é
 * convidada e entra nela fazendo o login a partir do convite, e cada uma transita entre
 * organizações. Nada é simulado.
 *
 * Os outros projetos provam o que cada tela faz com cada resposta; estes cenários provam que as
 * telas e a aplicação concordam: a criação que o formulário envia é a que a aplicação aceita e
 * repete com segurança, o token de um convite só chega à aplicação no corpo do aceite, e a
 * organização nomeada no endereço é a que a aplicação atende.
 *
 * Pré-condições: o ambiente está no ar e NEXUS_SYNTHETIC_USER_PASSWORD está definida
 * (../support/sign-in.js).
 *
 * Dados: toda execução cria uma organização da Ana (duas em um ambiente em que ela não tem
 * nenhuma), porque criá-la é o assunto do primeiro cenário, e uma organização nunca é excluída. A
 * aplicação permite a uma pessoa cinco criações de uma vez e depois uma a cada seis minutos, um
 * valor de produção que este arquivo não afrouxa: uma execução que encontra o limite gasto confere
 * a recusa que a pessoa vê e informa os cenários como pulados, nunca como aprovados. A repetição de
 * uma criação é cobrada como qualquer tentativa (docs/security/RATE_LIMITING.md), e por isso uma
 * criação que gasta o último crédito do limite deixa a repetição dela recusada: a organização
 * existe e os cenários seguintes a usam, e o primeiro é informado como pulado, porque a repetição
 * não foi provada.
 *
 * Os cenários rodam em ordem e compartilham o que os primeiros produzem, como faz a história.
 */
import { expect, test } from '@playwright/test';
import { DOCUMENT_CONTENT_SECURITY_POLICY } from '../../../content-security-policy.js';
import { expectAccessible } from '../support/accessibility.js';
import { watchConsole } from '../support/console.js';
import {
  createOrganizationWithinLimit,
  csrfHeader,
  issueInvitation,
  listOrganizations,
} from '../support/runtime-api.js';
import { ANA, BRUNO, CARLA, finishSignIn, signIn } from '../support/sign-in.js';

test.describe.configure({ mode: 'serial' });

/** O que distingue os dados desta execução dos dados de todas as outras. */
const RUN = Date.now().toString(36);

/** @type {{ id: string, name: string, slug: string } | undefined} a organização desta execução */
let created;

/** @type {string | undefined} o token do convite emitido para o Bruno nesta execução */
let invitation;

const NEEDS_ORGANIZATION = 'Needs the organization created by the first scenario of this run.';

/** As requisições de uma página que nomeiam uma organização no caminho, por identificador. */
function organizationsAskedFor(page) {
  const asked = [];
  page.on('request', (request) => {
    const match = new URL(request.url()).pathname.match(/\/app\/api\/v1\/organizations\/([^/]+)/);
    if (match) {
      asked.push(match[1]);
    }
  });
  return asked;
}

test('a person creates an organization through the form and becomes its owner', async ({
  page,
}) => {
  await signIn(page);
  await page.goto('/new-organization');
  const console = watchConsole(page);
  /** @type {import('@playwright/test').Request[]} */
  const creations = [];
  page.on('request', (request) => {
    if (request.method() === 'POST' && request.url().endsWith('/app/api/v1/organizations')) {
      creations.push(request);
    }
  });
  const organization = {
    name: `Laboratório de Integração ${RUN}`,
    slug: `laboratorio-de-integracao-${RUN}`,
  };

  await page.getByLabel('Nome da organização').fill(organization.name);
  // O identificador que o formulário derivou é o que a aplicação aceita.
  await expect(page.getByLabel('Identificador')).toHaveValue(organization.slug);
  await page.getByRole('button', { name: 'Criar organização' }).click();

  const refusal = page.getByRole('alert').filter({ hasText: 'Muitas tentativas em pouco tempo' });
  await Promise.race([page.waitForURL(/\/overview\?organization=/), refusal.waitFor()]);
  if (await refusal.isVisible()) {
    // O limite de criações está gasto neste ambiente. A pessoa mantém o que digitou e é avisada
    // para esperar; nada mais pode ser provado até o limite se recompor.
    await expect(page.getByLabel('Nome da organização')).toHaveValue(organization.name);
    await expect(page).toHaveURL(/\/new-organization$/);
    test.skip(true, 'The creation limit of this person is spent; the refusal was shown.');
  }

  // A aplicação a criou e o navegador está nela, avisado uma vez de que deu certo.
  const id = new URL(page.url()).searchParams.get('organization') ?? '';
  expect(id).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/);
  await expect(page.getByRole('status').filter({ hasText: 'Organização criada' })).toContainText(
    `Você é a pessoa proprietária de ${organization.name}.`,
  );
  await expect(page).toHaveURL(`/overview?organization=${id}`);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(organization.name);
  await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText('Proprietário');
  await expect(page.getByRole('region', { name: 'Dados da organização' })).toContainText(
    organization.slug,
  );
  await expect(
    page.getByRole('button', { name: `Organização atual: ${organization.name}` }),
  ).toBeVisible();
  // Ainda nada a contar: a página diz o que fazer primeiro, e o que já aconteceu.
  const steps = page.getByRole('region', { name: 'Primeiros passos' });
  await expect(steps).toContainText('0 de 3 feitos');
  await expect(steps.getByRole('link')).toHaveText(['Criar projeto', 'Convidar pessoas']);
  await expect(
    page.getByRole('region', { name: 'Atividades recentes' }).getByRole('listitem'),
  ).toContainText('Você criou a organização');
  console.expectClean();

  // Carregada de novo: a mesma organização, sob a política, e sem uma segunda confirmação.
  const answer = await page.reload();
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(organization.name);
  await expect(page.getByText('Organização criada')).toHaveCount(0);
  await expectAccessible(page);

  // O que o formulário enviou, enviado de novo como ele faz depois de uma resposta que nunca
  // chegou: a aplicação responde com a mesma organização e não cria nada.
  expect(creations).toHaveLength(1);
  const key = creations[0].headers()['idempotency-key'];
  expect(key).toMatch(/^[A-Za-z0-9_-]{16,128}$/);
  expect(creations[0].postDataJSON()).toEqual(organization);
  const repeated = await page.request.post('/app/api/v1/organizations', {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': key },
    data: organization,
  });
  if (repeated.status() === 429) {
    // A criação acima gastou o último crédito do limite, e a repetição foi recusada antes de chegar
    // ao registro da primeira tentativa. Tudo até aqui foi provado e a organização está lá para os
    // cenários seguintes; a repetição não foi.
    expect((await repeated.json()).code).toBe('request.rate_limited');
    created = { id, ...organization };
    test.skip(true, 'The creation spent the limit of this person; its repeat was refused.');
  }
  expect(repeated.status()).toBe(201);
  expect((await repeated.json()).id).toBe(id);
  const mine = await listOrganizations(page);
  expect(mine.filter(({ slug }) => slug === organization.slug)).toEqual([
    { id, ...organization, status: 'ACTIVE', role: 'OWNER' },
  ]);

  // E a lista da pessoa a mostra, com o papel.
  await page.goto('/organizations');
  const entry = page.getByRole('listitem').filter({ hasText: organization.name });
  await expect(entry).toContainText('Proprietário');
  await expect(entry.getByRole('link', { name: organization.name })).toHaveAttribute(
    'href',
    `/overview?organization=${id}`,
  );

  created = { id, ...organization };
});

test('the switcher changes organization, and two tabs stay on their own', async ({
  page,
  context,
}) => {
  test.skip(!created, NEEDS_ORGANIZATION);
  await signIn(page);
  // Uma segunda organização da mesma pessoa: uma que ela já tem, ou uma criada agora em um ambiente
  // em que a desta execução é a primeira dela.
  const others = (await listOrganizations(page)).filter(
    ({ id, status }) => id !== created.id && status === 'ACTIVE',
  );
  const other =
    others[0] ??
    (await createOrganizationWithinLimit(page, {
      name: `Laboratório de Troca ${RUN}`,
      slug: `laboratorio-de-troca-${RUN}`,
    }));
  test.skip(!other, 'Needs a second organization, and the creation limit of this person is spent.');

  const first = page;
  const askedByFirst = organizationsAskedFor(first);
  await first.goto(`/overview?organization=${created.id}`);
  await expect(first.getByRole('heading', { level: 1 })).toHaveText(created.name);

  // O seletor marca onde a pessoa está e leva à outra organização pelo endereço dela.
  await first.getByRole('button', { name: `Organização atual: ${created.name}` }).click();
  const menu = first.locator('.nx-org-switcher .dropdown-menu');
  await expect(menu.locator('[aria-current="true"]')).toContainText(created.name);
  const second = await context.newPage();
  const askedBySecond = organizationsAskedFor(second);
  await second.goto(`/overview?organization=${created.id}`);
  await second.getByRole('button', { name: `Organização atual: ${created.name}` }).click();
  await second
    .locator(`.nx-org-switcher .dropdown-menu a[href="/overview?organization=${other.id}"]`)
    .click();
  await expect(second).toHaveURL(`/overview?organization=${other.id}`);
  await expect(second.getByRole('heading', { level: 1 })).toHaveText(other.name);
  await expect(
    second.getByRole('button', { name: `Organização atual: ${other.name}` }),
  ).toBeVisible();

  // A primeira aba não acompanhou: menu fechado, recarregada, ela continua na própria organização.
  await first.bringToFront();
  await first.keyboard.press('Escape');
  await first.reload();
  await expect(first.getByRole('heading', { level: 1 })).toHaveText(created.name);
  await second.reload();
  await expect(second.getByRole('heading', { level: 1 })).toHaveText(other.name);

  // A primeira aba só pediu a organização dela; a segunda pediu uma, depois a outra.
  expect(new Set(askedByFirst)).toEqual(new Set([created.id]));
  expect(new Set(askedBySecond)).toEqual(new Set([created.id, other.id]));
  expect(askedBySecond.at(-1)).toBe(other.id);
  for (const tab of [first, second]) {
    expect(
      await tab.evaluate(() => window.localStorage.length + window.sessionStorage.length),
    ).toBe(0);
  }

  // Uma organização a que esta pessoa não pertence parece uma que não existe.
  await first.goto('/overview?organization=3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a');
  await expect(first.getByRole('heading', { level: 1 })).toHaveText(
    'Não encontramos esta organização',
  );
});

test('an invitation is refused to an account it was not sent to, and stays valid', async ({
  page,
  browser,
}) => {
  test.skip(!created, NEEDS_ORGANIZATION);
  // Emitir um convite na tela de membros é o assunto de runtime/members.spec.js; aqui a Ana emite
  // este pelo contrato, como faz aquela tela.
  await signIn(page);
  invitation = await issueInvitation(page, created.id, { email: BRUNO.email, role: 'MEMBER' });
  expect(invitation).toMatch(/^[A-Za-z0-9_-]{43}$/);

  // A Carla conseguiu o link. Ela tem uma conta, mas o convite não é dela.
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    await carla.goto(`/invitation#token=${invitation}`);
    await expect(carla.getByText(`Você entrou como ${CARLA.name}`)).toBeVisible();

    await carla.getByRole('button', { name: 'Aceitar convite' }).click();

    // Avisada do que conferir, e não de se o convite existe.
    const alert = carla.getByRole('alert');
    await expect(alert).toContainText('Não encontramos um convite para a sua conta');
    await expect(carla.getByRole('button', { name: 'Aceitar convite' })).toHaveCount(0);
    await expect(carla).toHaveURL(`/invitation#token=${invitation}`);
    // Ela não entrou em nada.
    expect((await listOrganizations(carla)).map(({ id }) => id)).not.toContain(created.id);
  } finally {
    await carlas.close();
  }
});

test('an invited person signs in from the invitation, accepts it and joins the organization', async ({
  browser,
}) => {
  test.skip(!created || !invitation, 'Needs the invitation issued by the previous scenario.');
  // O Bruno abre o link em um navegador sem sessão, como alguém que acabou de receber a mensagem.
  const brunos = await browser.newContext();
  try {
    /** @type {Array<{ url: string, referer: string }>} toda requisição deste navegador */
    const requests = [];
    brunos.on('request', (request) =>
      requests.push({ url: request.url(), referer: request.headers().referer ?? '' }),
    );
    /** @type {import('@playwright/test').Request[]} */
    const acceptances = [];
    brunos.on('request', (request) => {
      if (request.url().endsWith('/app/api/v1/invitations/accept')) {
        acceptances.push(request);
      }
    });
    const page = await brunos.newPage();
    const link = `/invitation#token=${invitation}`;

    await page.goto(link);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      'Você recebeu um convite para o Nexus',
    );

    // Ele entra em outra aba; esta mantém o convite.
    const [tab] = await Promise.all([
      brunos.waitForEvent('page'),
      page.getByRole('link', { name: 'Entrar em nova aba' }).click(),
    ]);
    await finishSignIn(tab, BRUNO);
    // A aba que entrou não recebeu nenhuma referência à página que tem o convite.
    expect(await tab.evaluate(() => window.opener)).toBeNull();
    await tab.close();

    // De volta ao convite: a página percebeu a sessão sozinha e ainda não aceitou nada.
    await page.bringToFront();
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Aceitar convite');
    await expect(page.getByText(`Você entrou como ${BRUNO.name}`)).toBeVisible();
    await expect(page).toHaveURL(link);
    expect(acceptances).toHaveLength(0);
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    // Ele entrou, com o papel que o convite levava, e é avisado disso uma vez.
    await expect(page).toHaveURL(`/overview?organization=${created.id}`);
    await expect(page.getByRole('status').filter({ hasText: 'Convite aceito' })).toContainText(
      `Você agora participa de ${created.name} como Membro.`,
    );
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(created.name);
    await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText('Membro');

    // O token chegou à aplicação uma vez, no corpo do aceite, e não esteve em nenhum endereço nem
    // em nenhum referrer de nada que este navegador pediu, o provedor incluído.
    expect(acceptances).toHaveLength(1);
    expect(acceptances[0].postDataJSON()).toEqual({ token: invitation });
    expect(
      requests.filter(
        ({ url, referer }) => url.includes(invitation) || referer.includes(invitation),
      ),
    ).toEqual([]);

    // A organização está na lista dele, e o link usado não serve mais a ninguém.
    await page.goto('/organizations');
    await expect(page.getByRole('listitem').filter({ hasText: created.name })).toContainText(
      'Membro',
    );
    await page.goto(link);
    await page.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(page.getByRole('alert')).toContainText('Este convite não está mais disponível');
    await expect(
      page.getByRole('main').getByRole('link', { name: 'Ver suas organizações' }),
    ).toBeVisible();
  } finally {
    await brunos.close();
  }
});

test('the person who invited sees the step completed, and a lost session closes the pages', async ({
  page,
  context,
}) => {
  test.skip(!created, NEEDS_ORGANIZATION);
  await signIn(page);
  await page.goto(`/overview?organization=${created.id}`);
  await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText('Proprietário');
  await expect(page.getByRole('button', { name: `Menu da conta de ${ANA.name}` })).toBeVisible();
  // O convite aceito completou um passo, e a trilha diz quem entrou.
  await expect(page.getByRole('region', { name: 'Primeiros passos' })).toContainText(
    '1 de 3 feitos',
  );
  await expect(
    page.getByRole('region', { name: 'Atividades recentes' }).getByRole('listitem').first(),
  ).toContainText(`${BRUNO.name} aceitou um convite e entrou na organização`);

  // A sessão termina com a página aberta; aqui, perdendo o cookie dela. O próximo carregamento de
  // qualquer página interna não encontra sessão e sai para a página de entrada.
  await context.clearCookies({ name: 'NEXUS_SESSION' });
  await page.reload();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
});
