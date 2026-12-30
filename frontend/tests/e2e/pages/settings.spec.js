/**
 * The settings of one organization (`/settings?organization=<id>`): the data that identify it,
 * who changes its name, and what happens when the name or the role changed meanwhile. The backend
 * answers are simulated, with the versions and the refusals of the contract
 * (tests/e2e/support/settings.js).
 */
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  CSRF_TOKEN,
  LUME,
  VERTICE,
  answerSession,
  problem,
  sessionExpired,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { waitUntilOpen } from '../support/dialogs.js';
import { simulateSettings } from '../support/settings.js';
import { expect, test } from '../support/test.js';

/** The address of the settings of an organization. */
const settingsOf = ({ id }) => `/settings?organization=${id}`;

const heading = (page) => page.getByRole('heading', { level: 1 });
const nav = (page) => page.getByRole('navigation', { name: 'Seções da organização' });
const data = (page) => page.getByRole('region', { name: 'Dados da organização' });
const rename = (page) => page.getByRole('button', { name: 'Alterar nome' });
const dialog = (page) => page.getByRole('dialog', { name: 'Alterar o nome da organização' });
const nameField = (page) => dialog(page).getByLabel('Nome', { exact: true });
const save = (page) => dialog(page).getByRole('button', { name: 'Salvar alterações' });
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/** The pairs on screen, as the reader sees them. */
const details = (page) =>
  data(page)
    .locator('.nx-detail-list')
    .evaluate((terms) =>
      Object.fromEntries(
        [...terms.querySelectorAll('dt')].map((term) => [
          term.textContent,
          term.nextElementSibling.textContent.trim(),
        ]),
      ),
    );

/**
 * Opens the page with the simulated backend and waits for the data.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] the role of the person in the organization
 * @param {'load' | 'domcontentloaded'} [options.waitUntil] what the visit waits for before the
 *   data; `load` includes the typeface
 */
async function openSettings(page, { role = 'OWNER', waitUntil = 'load' } = {}) {
  const organization = { ...AURORA, role };
  await signedInWith(page, { organizations: [organization, LUME, VERTICE] });
  const settings = await simulateSettings(page, organization);
  await page.goto(settingsOf(AURORA), { waitUntil });
  await expect(heading(page)).toHaveText('Configurações');
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return settings;
}

test.describe('settings of an organization', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('shows a proprietário the data of the organization and what may change', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const settings = await openSettings(page);

    await expect(page).toHaveTitle(`Configurações · ${AURORA.name} · Nexus`);
    expect(await details(page)).toEqual({
      Nome: AURORA.name,
      Identificador: AURORA.slug,
      Situação: 'Ativa',
      'Seu papel': 'Proprietário',
      'Código para integrações': AURORA.id,
    });
    await expect(rename(page)).toBeVisible();
    await expect(
      page.getByRole('region', { name: 'O que pode mudar' }).getByRole('listitem'),
    ).toHaveText([
      'O nome: só quem é proprietário altera. A mudança fica registrada na auditoria.',
      'O identificador: foi definido na criação e não muda.',
      'A situação: só a equipe que opera o Nexus suspende ou reativa uma organização.',
    ]);
    expect(settings.requests.map(({ method }) => method)).toEqual(['GET']);
    console.expectClean();
  });

  test('is the last section of the organization, and stays in sight on a phone', async ({
    page,
  }) => {
    await openSettings(page);

    const current = nav(page).getByRole('link', { name: 'Configurações' });
    await expect(nav(page).getByRole('link').last()).toHaveText('Configurações');
    await expect(current).toHaveAttribute('aria-current', 'page');
    await expect(current).toBeInViewport({ ratio: 1 });
    expect(await page.evaluate(() => window.scrollY)).toBe(0);
  });

  /*
   * The row is placed before the typeface arrives, with the letters of the fallback. Here the
   * fallback is a narrow one and the typeface is held back, so the names always grow afterwards:
   * left to chance, this only showed on a slow machine.
   */
  test('stays in sight on a phone when the typeface arrives after the page', async ({
    page,
    isMobile,
  }) => {
    test.skip(!isMobile, 'the row only scrolls where the sections do not fit');
    await page.addInitScript(() => {
      document.addEventListener('readystatechange', () => {
        document.documentElement.style.setProperty('--nx-font-sans', "'Inter Variable', FreeSerif");
      });
    });
    let deliver;
    const delivered = new Promise((resolve) => {
      deliver = resolve;
    });
    await page.route('**/*.woff2', async (route) => {
      await delivered;
      await route.continue();
    });
    const rowWidth = () => nav(page).evaluate((row) => row.scrollWidth);

    await openSettings(page, { waitUntil: 'domcontentloaded' });
    const before = await rowWidth();
    deliver();

    // Without this the test would prove nothing where the fallback is as wide as the typeface.
    await expect.poll(rowWidth).toBeGreaterThan(before);
    await expect(nav(page).getByRole('link', { name: 'Configurações' })).toBeInViewport({
      ratio: 1,
    });
  });

  test('shows an administrador the same data, and offers no change', async ({ page }) => {
    await openSettings(page, { role: 'ADMIN' });

    expect(await details(page)).toMatchObject({ Nome: AURORA.name, 'Seu papel': 'Administrador' });
    await expect(rename(page)).toBeHidden();
    await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
    await expect(page.getByRole('main')).toContainText('só quem é proprietário altera');
    await expectAccessible(page);
  });

  for (const [role, label] of [
    ['MANAGER', 'Gestor'],
    ['MEMBER', 'Membro'],
    ['VIEWER', 'Leitor'],
  ]) {
    test(`tells ${role} whose page it is, and asks for nothing`, async ({ page }) => {
      const organization = { ...AURORA, role };
      await signedInWith(page, { organizations: [organization] });
      const settings = await simulateSettings(page, organization);

      await page.goto(settingsOf(AURORA));

      await expect(heading(page)).toHaveText('Seu papel não dá acesso às configurações');
      await expect(page.getByRole('main')).toContainText(
        `O nome e o identificador da organização estão na visão geral. Seu papel aqui é ${label}.`,
      );
      await expect(page.getByRole('link', { name: 'Voltar à visão geral' })).toHaveAttribute(
        'href',
        `/overview?organization=${AURORA.id}`,
      );
      await expect(nav(page).getByRole('link', { name: 'Configurações' })).toHaveCount(0);
      expect(settings.requests).toEqual([]);
      await expectAccessible(page);
    });
  }

  // ----------------------------------------------------------------------- the change of name

  test('changes the name on the version on screen, everywhere the page has it', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const settings = await openSettings(page);

    await rename(page).click();
    await expect(nameField(page)).toHaveValue(AURORA.name);
    await expect(nameField(page)).toBeFocused();
    await nameField(page).fill('  Aurora   Digital ');
    await save(page).click();

    await expect(dialog(page)).toHaveCount(0);
    await expect(toast(page, 'Nome alterado')).toContainText('Aurora Digital');
    expect(await details(page)).toMatchObject({
      Nome: 'Aurora Digital',
      Identificador: AURORA.slug,
    });
    await expect(page.locator('.nx-page-header__eyebrow')).toHaveText('Aurora Digital');
    await expect(page).toHaveTitle('Configurações · Aurora Digital · Nexus');
    await expect(page.getByRole('banner')).toContainText('Aurora Digital');
    await expect(page.getByRole('banner')).not.toContainText(AURORA.name);
    await expect(rename(page)).toBeFocused();
    // Only the name travels, as it is going to be stored, on the version the person saw.
    expect(settings.changes()).toEqual([
      {
        method: 'PATCH',
        body: { name: 'Aurora Digital' },
        ifMatch: '"3.OWNER"',
        csrf: CSRF_TOKEN,
      },
    ]);
    console.expectClean();
  });

  test('changes the name twice in a row, the second time on the new version', async ({ page }) => {
    const settings = await openSettings(page);

    for (const name of ['Aurora Digital', 'Aurora Estúdio']) {
      await rename(page).click();
      await nameField(page).fill(name);
      await save(page).click();
      await expect(dialog(page)).toHaveCount(0);
      await expect(page.locator('.nx-page-header__eyebrow')).toHaveText(name);
    }

    expect(settings.changes().map(({ ifMatch }) => ifMatch)).toEqual(['"3.OWNER"', '"4.OWNER"']);
  });

  for (const [description, typed, message] of [
    ['an empty name', '   ', 'Informe o nome da organização.'],
    ['the same name', `  ${AURORA.name} `, 'O nome continua o mesmo.'],
  ]) {
    test(`says what is wrong with ${description} and sends nothing`, async ({ page }) => {
      const settings = await openSettings(page);
      await rename(page).click();
      await nameField(page).fill(typed);

      await save(page).click();

      await expect(dialog(page)).toContainText(message);
      expect(settings.changes()).toEqual([]);
      await expectAccessible(page);
    });
  }

  test('takes a name of 150 characters, counted as a person counts them, and not one more', async ({
    page,
  }) => {
    const settings = await openSettings(page);
    await rename(page).click();

    // One too many is said, and nothing of it is cut in silence.
    await nameField(page).fill('a'.repeat(151));
    await save(page).click();
    await expect(nameField(page)).toHaveAccessibleDescription(/Use até 150 caracteres no nome\./);
    await expect(nameField(page)).toHaveValue('a'.repeat(151));
    expect(settings.changes()).toEqual([]);

    // The spaces around a pasted name do not count, and a symbol counts as one.
    const longest = `${'a'.repeat(149)}😀`;
    await nameField(page).fill(`  ${longest}  `);
    await save(page).click();

    await expect(dialog(page)).toHaveCount(0);
    expect(settings.changes().map(({ body }) => body)).toEqual([{ name: longest }]);
    // The longest name there is does not push the page sideways.
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
    expect(overflow).toBeLessThanOrEqual(0);
  });

  test('shows on the field the name the backend refused, and keeps what was typed', async ({
    page,
  }) => {
    const settings = await openSettings(page);
    settings.refuseNext('PATCH', problem(400, 'organization.invalid_name'));
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');

    await save(page).click();

    await expect(nameField(page)).toHaveAccessibleDescription(
      /não pode ter caracteres de controle/,
    );
    await expect(nameField(page)).toHaveValue('Aurora Digital');
    await expect(nameField(page)).toBeFocused();
  });

  test('sends one change however many times the button is pressed', async ({ page }) => {
    const settings = await openSettings(page);
    const held = settings.hold('PATCH');
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');

    await nameField(page).press('Enter');
    await expect(save(page)).toBeDisabled();
    await page.keyboard.press('Enter');
    await page.keyboard.press('Escape');
    await expect(dialog(page)).toBeVisible();
    held.release();

    await expect(dialog(page)).toHaveCount(0);
    expect(settings.changes()).toHaveLength(1);
  });

  test('changes nothing when the dialog is cancelled', async ({ page }) => {
    const settings = await openSettings(page);
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');

    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

    await expect(dialog(page)).toHaveCount(0);
    await expect(rename(page)).toBeFocused();
    expect(await details(page)).toMatchObject({ Nome: AURORA.name });
    expect(settings.changes()).toEqual([]);
  });

  // --------------------------------------------------------- what somebody else did meanwhile

  test('overwrites nothing when somebody changed the name meanwhile, and asks the person', async ({
    page,
  }) => {
    const settings = await openSettings(page);
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');
    settings.renamedElsewhere('Aurora Criativa');

    await save(page).click();

    // Both names are on screen: the one in force and the one the person wrote.
    await expect(dialog(page).getByRole('alert')).toContainText(
      'O nome mudou enquanto você editava',
    );
    await expect(dialog(page)).toContainText('Nome atual');
    await expect(dialog(page)).toContainText('Aurora Criativa');
    await expect(nameField(page)).toHaveValue('Aurora Digital');
    expect(settings.organization.name).toBe('Aurora Criativa');
    expect(settings.changes()).toHaveLength(1);
    // The page behind already shows the name in force.
    await expect(page.locator('.nx-page-header__eyebrow')).toHaveText('Aurora Criativa');
    await expect(page).toHaveTitle('Configurações · Aurora Criativa · Nexus');
    await expectAccessible(page);

    // Saving again is the decision of the person, on the version they have just seen.
    await save(page).click();

    await expect(dialog(page)).toHaveCount(0);
    expect(settings.organization.name).toBe('Aurora Digital');
    expect(settings.changes().map(({ ifMatch }) => ifMatch)).toEqual(['"3.OWNER"', '"4.OWNER"']);
  });

  test('says that the person no longer changes the name when their role changed meanwhile', async ({
    page,
  }) => {
    const settings = await openSettings(page);
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');
    settings.roleChangedElsewhere('ADMIN');

    await save(page).click();

    await expect(dialog(page).getByRole('alert')).toContainText(
      'Seu papel na organização não permite esta ação.',
    );
    await expect(nameField(page)).toHaveValue('Aurora Digital');
    expect(settings.changes()).toHaveLength(1);
    // Closing reads the organization again: the button leaves with the role that offered it.
    await waitUntilOpen(dialog(page));
    await page.keyboard.press('Escape');
    await expect(dialog(page)).toHaveCount(0);
    await expect(rename(page)).toBeHidden();
    expect(await details(page)).toMatchObject({ Nome: AURORA.name, 'Seu papel': 'Administrador' });
    expect(settings.organization.name).toBe(AURORA.name);
  });

  test('brings the sections up to date when the reading says that the role is another', async ({
    page,
  }) => {
    await signedInWith(page);
    const settings = await simulateSettings(page, AURORA);
    settings.roleChangedElsewhere('MANAGER');

    await page.goto(settingsOf(AURORA));

    await expect(data(page)).toContainText('Gestor');
    await expect(rename(page)).toBeHidden();
    await expect(nav(page).getByRole('link')).toHaveText([
      'Visão geral',
      'Projetos',
      'Membros',
      'Plano',
    ]);
  });

  for (const [description, answer, title] of [
    [
      'the role was changed during the change',
      problem(409, 'organization.membership_changed_concurrently'),
      'Seu papel mudou durante a ação',
    ],
    [
      'the service is unavailable',
      problem(503, 'platform.dependency_unavailable'),
      'Serviço temporariamente indisponível',
    ],
  ]) {
    test(`keeps the dialog and what was typed when ${description}`, async ({ page }) => {
      const settings = await openSettings(page);
      settings.refuseNext('PATCH', answer);
      await rename(page).click();
      await nameField(page).fill('Aurora Digital');

      await save(page).click();

      await expect(dialog(page).getByRole('alert')).toContainText(title);
      await expect(nameField(page)).toHaveValue('Aurora Digital');
      // Nothing is sent again by the page.
      expect(settings.changes()).toHaveLength(1);
    });
  }

  // ------------------------------------------------------------------------ what the page reads

  test('writes the name as text, wherever it is', async ({ page }) => {
    const name = '<img src=x onerror=document.title="x">';
    const organization = { ...AURORA, name };
    await signedInWith(page, { organizations: [organization] });
    await simulateSettings(page, organization);

    await page.goto(settingsOf(AURORA));

    await expect(data(page)).toContainText(name);
    await expect(page.locator('.nx-page-header__eyebrow')).toHaveText(name);
    await expect(page).toHaveTitle(`Configurações · ${name} · Nexus`);
    await expect(page.locator('img[src="x"]')).toHaveCount(0);
  });

  test('takes the name the reading brings when it is newer than the one of the list', async ({
    page,
  }) => {
    await signedInWith(page);
    const settings = await simulateSettings(page, AURORA);
    settings.renamedElsewhere('Aurora Criativa');

    await page.goto(settingsOf(AURORA));

    await expect(page.locator('.nx-page-header__eyebrow')).toHaveText('Aurora Criativa');
    await expect(page.getByRole('banner')).toContainText('Aurora Criativa');
    await expect(page).toHaveTitle('Configurações · Aurora Criativa · Nexus');
  });

  test('data that could not be read say so, offer no change, and are read again', async ({
    page,
  }) => {
    const reference = 'c0ffee00-0000-4000-8000-000000000011';
    await signedInWith(page);
    const settings = await simulateSettings(page, AURORA);
    settings.refuseNext('GET', problem(503, 'platform.dependency_unavailable', reference));

    await page.goto(settingsOf(AURORA));

    const alert = data(page).getByRole('alert');
    await expect(alert).toContainText('Serviço temporariamente indisponível');
    await expect(alert).toContainText(reference);
    // There is no version to change yet.
    await expect(rename(page)).toBeHidden();

    await data(page).getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(rename(page)).toBeVisible();
    await expect(page.getByRole('main').getByRole('alert')).toHaveCount(0);
  });

  test('a suspension found by the change replaces the whole page', async ({ page }) => {
    const settings = await openSettings(page);
    settings.refuseNext('PATCH', problem(403, 'tenant.suspended'));
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');

    await save(page).click();

    await expect(heading(page)).toHaveText(`${AURORA.name} está suspensa`);
    await expect(dialog(page)).toHaveCount(0);
    await expect(nav(page)).toHaveCount(0);
  });

  test('a session that ended keeps what was typed and is announced once', async ({ page }) => {
    const settings = await openSettings(page);
    settings.refuseNext('PATCH', sessionExpired());
    await rename(page).click();
    await nameField(page).fill('Aurora Digital');

    await save(page).click();

    await expect(dialog(page)).toContainText('Sua sessão terminou');
    await expect(page.getByText('Sua sessão terminou')).toHaveCount(1);
    await expect(nameField(page)).toHaveValue('Aurora Digital');
    expect(settings.changes()).toHaveLength(1);
  });

  test('explains a suspended organization and asks for nothing of it', async ({ page }) => {
    await signedInWith(page);
    const settings = await simulateSettings(page, VERTICE);

    await page.goto(settingsOf(VERTICE));

    await expect(heading(page)).toHaveText(`${VERTICE.name} está suspensa`);
    expect(settings.requests).toEqual([]);
  });

  for (const [description, query] of [
    [
      'an organization that is not of the person',
      '?organization=3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a',
    ],
    ['no organization', ''],
    ['a value that is no identifier', '?organization=estudio-aurora'],
  ]) {
    test(`shows nothing for an address with ${description}`, async ({ page }) => {
      const asked = [];
      page.on('request', (request) => {
        if (/\/organizations\/./.test(new URL(request.url()).pathname)) {
          asked.push(request.url());
        }
      });
      await signedInWith(page);

      await page.goto(`/settings${query}`);

      await expect(heading(page)).toHaveText('Não encontramos esta organização');
      expect(asked).toEqual([]);
    });
  }

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto(settingsOf(AURORA));

    await expect(page).toHaveURL(/\/$/);
  });

  test('has no accessibility violation, with the dialog closed and open', async ({ page }) => {
    await openSettings(page);
    await expectAccessible(page);

    await rename(page).click();
    await expect(nameField(page)).toBeFocused();
    await expectAccessible(page);
  });
});
