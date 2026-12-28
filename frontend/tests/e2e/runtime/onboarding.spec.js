/**
 * The first access of a company, end to end, on the built interface served by the real
 * application with the real identity provider: a person creates an organization, another one is
 * invited and joins it by signing in from the invitation, and each of them moves between
 * organizations. Nothing is simulated.
 *
 * The other projects prove what each screen does with each answer; these scenarios prove that the
 * screens and the application agree: the creation the form sends is the one the application
 * accepts and repeats safely, the token of an invitation reaches the application only in the body
 * of the acceptance, and the organization named in the address is the one the application serves.
 *
 * Preconditions: the environment is up and NEXUS_SYNTHETIC_USER_PASSWORD is set (../support/
 * sign-in.js).
 *
 * Data: every run creates one organization owned by Ana (two on an environment where she has
 * none), because creating it is what the first scenario is about, and an organization is never
 * deleted. The application allows a person five creations at once and then one every six minutes,
 * a production value this file does not relax: a run that finds the limit spent checks the
 * refusal the person sees and reports the scenarios as skipped, never as passed. The repeat of a
 * creation is charged like any attempt (docs/security/RATE_LIMITING.md), so a creation that takes
 * the last of the limit leaves its repeat refused: the organization exists and the scenarios that
 * follow use it, and the first one is reported as skipped, because the repeat was not proven.
 *
 * The scenarios run in order and share what the first ones produce, as the story does.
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

/** What distinguishes the data of this run from the data of every other. */
const RUN = Date.now().toString(36);

/** @type {{ id: string, name: string, slug: string } | undefined} the organization of this run */
let created;

/** @type {string | undefined} the token of the invitation issued to Bruno in this run */
let invitation;

const NEEDS_ORGANIZATION = 'Needs the organization created by the first scenario of this run.';

/** The requests of a page that name an organization in their path, by identifier. */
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
  // The identifier the form derived is the one the application accepts.
  await expect(page.getByLabel('Identificador')).toHaveValue(organization.slug);
  await page.getByRole('button', { name: 'Criar organização' }).click();

  const refusal = page.getByRole('alert').filter({ hasText: 'Muitas tentativas em pouco tempo' });
  await Promise.race([page.waitForURL(/\/overview\?organization=/), refusal.waitFor()]);
  if (await refusal.isVisible()) {
    // The limit of creations is spent on this environment. The person keeps what they typed and
    // is told to wait; nothing else can be proven until the limit recovers.
    await expect(page.getByLabel('Nome da organização')).toHaveValue(organization.name);
    await expect(page).toHaveURL(/\/new-organization$/);
    test.skip(true, 'The creation limit of this person is spent; the refusal was shown.');
  }

  // The application created it and the browser is on it, told once that it worked.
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
  // Nothing to count yet: the page says what to do first, and what already happened.
  const steps = page.getByRole('region', { name: 'Primeiros passos' });
  await expect(steps).toContainText('0 de 3 feitos');
  await expect(steps.getByRole('link')).toHaveText(['Criar projeto', 'Convidar pessoas']);
  await expect(
    page.getByRole('region', { name: 'Atividades recentes' }).getByRole('listitem'),
  ).toContainText('Você criou a organização');
  console.expectClean();

  // Loaded again: the same organization, under the policy, and no second confirmation.
  const answer = await page.reload();
  expect(answer?.headers()['content-security-policy']).toBe(DOCUMENT_CONTENT_SECURITY_POLICY);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText(organization.name);
  await expect(page.getByText('Organização criada')).toHaveCount(0);
  await expectAccessible(page);

  // What the form sent, sent again as the form does after an answer that never arrived: the
  // application answers with the same organization and creates nothing.
  expect(creations).toHaveLength(1);
  const key = creations[0].headers()['idempotency-key'];
  expect(key).toMatch(/^[A-Za-z0-9_-]{16,128}$/);
  expect(creations[0].postDataJSON()).toEqual(organization);
  const repeated = await page.request.post('/app/api/v1/organizations', {
    headers: { ...(await csrfHeader(page)), 'Idempotency-Key': key },
    data: organization,
  });
  if (repeated.status() === 429) {
    // The creation above took the last of the limit, and the repeat was refused before it
    // reached the record of the first attempt. Everything up to here was proven and the
    // organization is there for the scenarios that follow; the repeat was not.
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

  // And the list of the person shows it, with the role.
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
  // A second organization of the same person: one she already has, or one created now on an
  // environment where the organization of this run is her first.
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

  // The switcher marks where the person is and leads to the other organization by its address.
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

  // The first tab did not follow: closed menu, reloaded, it is still on its organization.
  await first.bringToFront();
  await first.keyboard.press('Escape');
  await first.reload();
  await expect(first.getByRole('heading', { level: 1 })).toHaveText(created.name);
  await second.reload();
  await expect(second.getByRole('heading', { level: 1 })).toHaveText(other.name);

  // The first tab only ever asked for its organization; the second asked for one, then the other.
  expect(new Set(askedByFirst)).toEqual(new Set([created.id]));
  expect(new Set(askedBySecond)).toEqual(new Set([created.id, other.id]));
  expect(askedBySecond.at(-1)).toBe(other.id);
  for (const tab of [first, second]) {
    expect(
      await tab.evaluate(() => window.localStorage.length + window.sessionStorage.length),
    ).toBe(0);
  }

  // An organization this person does not belong to looks like one that does not exist.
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
  // Issuing an invitation on the members screen is what runtime/members.spec.js is about; here
  // Ana issues this one through the contract, as that screen does.
  await signIn(page);
  invitation = await issueInvitation(page, created.id, { email: BRUNO.email, role: 'MEMBER' });
  expect(invitation).toMatch(/^[A-Za-z0-9_-]{43}$/);

  // Carla got hold of the link. She has an account, but the invitation is not hers.
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    await carla.goto(`/invitation#token=${invitation}`);
    await expect(carla.getByText(`Você entrou como ${CARLA.name}`)).toBeVisible();

    await carla.getByRole('button', { name: 'Aceitar convite' }).click();

    // Told what to check, and not whether the invitation exists.
    const alert = carla.getByRole('alert');
    await expect(alert).toContainText('Não encontramos um convite para a sua conta');
    await expect(carla.getByRole('button', { name: 'Aceitar convite' })).toHaveCount(0);
    await expect(carla).toHaveURL(`/invitation#token=${invitation}`);
    // She joined nothing.
    expect((await listOrganizations(carla)).map(({ id }) => id)).not.toContain(created.id);
  } finally {
    await carlas.close();
  }
});

test('an invited person signs in from the invitation, accepts it and joins the organization', async ({
  browser,
}) => {
  test.skip(!created || !invitation, 'Needs the invitation issued by the previous scenario.');
  // Bruno opens the link on a browser that has no session, as somebody who just got the message.
  const brunos = await browser.newContext();
  try {
    /** @type {Array<{ url: string, referer: string }>} every request of this browser */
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

    // He signs in on another tab; this one keeps the invitation.
    const [tab] = await Promise.all([
      brunos.waitForEvent('page'),
      page.getByRole('link', { name: 'Entrar em nova aba' }).click(),
    ]);
    await finishSignIn(tab, BRUNO);
    // The tab that signed in got no handle on the page that holds the invitation.
    expect(await tab.evaluate(() => window.opener)).toBeNull();
    await tab.close();

    // Back on the invitation: the page noticed the session by itself and accepted nothing yet.
    await page.bringToFront();
    await page.evaluate(() => window.dispatchEvent(new Event('focus')));
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Aceitar convite');
    await expect(page.getByText(`Você entrou como ${BRUNO.name}`)).toBeVisible();
    await expect(page).toHaveURL(link);
    expect(acceptances).toHaveLength(0);
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Aceitar convite' }).click();

    // He is in, with the role the invitation carried, and told so once.
    await expect(page).toHaveURL(`/overview?organization=${created.id}`);
    await expect(page.getByRole('status').filter({ hasText: 'Convite aceito' })).toContainText(
      `Você agora participa de ${created.name} como Membro.`,
    );
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(created.name);
    await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText('Membro');

    // The token reached the application once, in the body of the acceptance, and was in no
    // address and in no referrer of anything this browser asked for, the provider included.
    expect(acceptances).toHaveLength(1);
    expect(acceptances[0].postDataJSON()).toEqual({ token: invitation });
    expect(
      requests.filter(
        ({ url, referer }) => url.includes(invitation) || referer.includes(invitation),
      ),
    ).toEqual([]);

    // The organization is on his list, and the used link is of no further use to anybody.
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
  // The accepted invitation completed a step, and the trail says who entered.
  await expect(page.getByRole('region', { name: 'Primeiros passos' })).toContainText(
    '1 de 3 feitos',
  );
  await expect(
    page.getByRole('region', { name: 'Atividades recentes' }).getByRole('listitem').first(),
  ).toContainText(`${BRUNO.name} aceitou um convite e entrou na organização`);

  // The session ends while the page is open; here, by losing its cookie. The next load of any
  // internal page finds no session and leaves for the entry page.
  await context.clearCookies({ name: 'NEXUS_SESSION' });
  await page.reload();
  await expect(page).toHaveURL(/\/$/);
  await expect(page.getByRole('link', { name: 'Entrar' }).first()).toBeVisible();
});
