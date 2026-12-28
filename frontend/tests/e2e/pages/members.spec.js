/**
 * The members and invitations of one organization (`/members?organization=<id>`): what each role
 * is offered, the two lists with their states, and every change the page makes, with the refusals
 * the contract defines. The backend is simulated and keeps state between requests
 * (tests/e2e/support/people.js), so a list read after a change shows that change.
 *
 * What these tests cannot prove is that the backend applies the rules the screen describes; that
 * is proven by the backend's own suites and, end to end, by tests/e2e/runtime/members.spec.js.
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  INVITATION_TOKEN,
  LUME,
  SESSION,
  VERTICE,
  answerOrganization,
  answerSession,
  problem,
  sessionExpired,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import {
  ANA,
  BRUNO,
  CARLA,
  DAVI,
  ELISA,
  UNNAMED,
  invitations,
  members,
  simulatePeople,
} from '../support/people.js';

const MEMBERS = `/members?organization=${AURORA.id}`;

/** The names of the people in the list on screen, in order. */
const namesIn = (list) => list.locator('.nx-people__name > span:first-child').allTextContents();

/** The entry of one person or one invitation. */
const entry = (list, text) => list.getByRole('listitem').filter({ hasText: text });

/**
 * Opens the page as the signed-in person with a role in the organization of the tests.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] the role of the signed-in person
 * @param {object} [options.state] the members and invitations of the simulated backend
 * @returns {Promise<Awaited<ReturnType<typeof simulatePeople>>>} the simulated backend
 */
async function openAs(page, { role = 'OWNER', state = {} } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const people = await simulatePeople(page, AURORA.id, { members: members(role), ...state });
  await page.goto(MEMBERS);
  await expect(page.getByRole('heading', { level: 1, name: 'Membros' })).toBeVisible();
  // The title is there before the lists are: a scenario that counts requests, or reads what is on
  // screen, starts once the first read of each is over.
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return people;
}

const activeMembers = (page) => page.getByRole('list', { name: 'Membros ativos' });
const invitationList = (page) => page.getByRole('list', { name: 'Convites' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/**
 * Asserts that a dialog which may not be left is still there after every way of leaving it was
 * tried. Bootstrap takes the `show` class away the moment a dialog starts to close, so the class
 * still being there right after the attempts is a verdict, not a matter of timing.
 */
async function expectCannotBeLeft(page, isMobile) {
  await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toBeHidden();
  await page.keyboard.press('Escape');
  if (!isMobile) {
    // Outside the dialog, on the backdrop.
    await page.mouse.click(5, 5);
  }
  await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
  await expect(page.locator('.modal')).toHaveCount(1);
}

/** Thirty members, one page and a bit: enough for the list to offer a second page. */
const manyMembers = () =>
  Array.from({ length: 30 }, (_, index) => ({
    identityId: `d0000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
    displayName: `Pessoa ${String(index + 1).padStart(2, '0')}`,
    role: 'MEMBER',
    status: 'ACTIVE',
    joinedAt: '2027-01-10T12:00:00Z',
    revokedAt: null,
  }));

test.describe('members page', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  // ------------------------------------------------------------------------ what a role sees

  test('shows a proprietário who participates, with which role, and who was invited', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const people = await openAs(page);

    await expect(page).toHaveTitle(`Membros · ${AURORA.name} · Nexus`);
    const list = activeMembers(page);
    await expect(list.getByRole('listitem')).toHaveCount(6);
    expect(await namesIn(list)).toEqual([
      'Bruno Lima',
      'Ana Souza',
      'Carla Mendes',
      'Davi Rocha',
      'Elisa Prado',
      'Pessoa sem nome (final 9da4)',
    ]);
    // The person's own entry is marked, and says in full what its second button does.
    const own = entry(list, 'Bruno Lima');
    await expect(own).toContainText('Você');
    await expect(own).toContainText('Proprietário');
    await expect(own).toContainText('Entrou em 11 de dez. de 2026');
    await expect(own.getByRole('button', { name: 'Sair da organização' })).toBeVisible();
    // A proprietário changes and removes anyone, the other proprietário included.
    await expect(list.getByRole('button', { name: /^Alterar papel/ })).toHaveCount(6);
    await expect(list.getByRole('button', { name: /^Remover / })).toHaveCount(5);
    await expect(entry(list, 'Elisa Prado')).toContainText('Leitor');

    const invited = invitationList(page);
    await expect(invited.getByRole('listitem')).toHaveCount(5);
    const pending = entry(invited, 'gabriela.nunes@example.com');
    await expect(pending).toContainText('Membro');
    await expect(pending).toContainText('Pendente');
    await expect(pending).toContainText(
      // With the hour, on the clock of the person: the invitation is refused from that instant
      // on, not from the end of that day.
      'Criado em 19 de jan. de 2027 por você · Vence em 26 de jan. de 2027, 09:00',
    );
    // Issued by somebody else: the contract gives no name, and the page invents none.
    await expect(entry(invited, 'heitor.alves@example.com')).not.toContainText('por você');
    await expect(entry(invited, 'iris.campos@example.com')).toContainText('Aceito');
    await expect(entry(invited, 'joao.pires@example.com')).toContainText('Revogado');
    // Past its validity and never accepted: named as such, with the day it stopped working.
    const expired = entry(invited, 'karina.dias@example.com');
    await expect(expired).toContainText('Vencido');
    await expect(expired).toContainText('Venceu em 12 de jan. de 2027');
    // Only what is still pending can be revoked.
    await expect(invited.getByRole('button', { name: /^Revogar/ })).toHaveCount(2);
    await expect(page.getByRole('main')).toContainText('O Nexus não envia e-mail');

    // One request per list, with the page size of the product, and nothing else.
    expect(people.requests.map(({ method, resource }) => `${method} ${resource}`).sort()).toEqual([
      'GET /invitations?limit=25',
      'GET /members?status=ACTIVE&limit=25',
    ]);
    await expect(page.locator('#members-content')).not.toHaveAttribute('aria-busy');
    console.expectClean();
  });

  test('marks the page in the navigation of the organization and leads back to the overview', async ({
    page,
  }) => {
    await openAs(page);
    await answerOrganization(page, AURORA.id, AURORA);
    const nav = page.getByRole('navigation', { name: 'Seções da organização' });

    await expect(nav.getByRole('link', { name: 'Membros' })).toHaveAttribute(
      'aria-current',
      'page',
    );
    await expect(nav.getByRole('link', { name: 'Visão geral' })).not.toHaveAttribute(
      'aria-current',
    );

    await nav.getByRole('link', { name: 'Visão geral' }).click();
    await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);
    const back = page.getByRole('navigation', { name: 'Seções da organização' });
    await expect(back.getByRole('link', { name: 'Visão geral' })).toHaveAttribute(
      'aria-current',
      'page',
    );
    await back.getByRole('link', { name: 'Membros' }).click();
    await expect(page).toHaveURL(MEMBERS);
  });

  test('offers an administrador everything except what belongs to a proprietário', async ({
    page,
  }) => {
    const withOwner = members('ADMIN').map((member) =>
      member.identityId === ANA.identityId ? { ...member, role: 'OWNER' } : member,
    );
    await openAs(page, { role: 'ADMIN', state: { members: withOwner } });
    const list = activeMembers(page);
    await expect(list.getByRole('listitem')).toHaveCount(6);

    // The proprietária is listed and cannot be touched.
    await expect(entry(list, 'Ana Souza')).toContainText('Proprietário');
    await expect(entry(list, 'Ana Souza').getByRole('button')).toHaveCount(0);
    await expect(entry(list, 'Carla Mendes').getByRole('button')).toHaveCount(2);

    // The role of proprietário is not among the ones an administrador grants.
    await list.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
    await expect(dialog(page).getByRole('radio')).toHaveCount(4);
    await expect(dialog(page).getByRole('radio', { name: 'Proprietário' })).toHaveCount(0);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await expect(dialog(page)).toHaveCount(0);

    // Nor is the invitation that grants it revocable, or creatable.
    const invited = invitationList(page);
    await expect(entry(invited, 'heitor.alves@example.com').getByRole('button')).toHaveCount(0);
    await expect(
      entry(invited, 'gabriela.nunes@example.com').getByRole('button', { name: /^Revogar/ }),
    ).toBeVisible();
    await page.getByRole('button', { name: 'Convidar pessoa' }).click();
    await expect(dialog(page).getByRole('radio')).toHaveCount(4);
    await expect(dialog(page).getByRole('radio', { name: 'Proprietário' })).toHaveCount(0);
  });

  test('lets a gestor read the members and asks for nothing else', async ({ page }) => {
    const console = watchConsole(page);
    const people = await openAs(page, { role: 'MANAGER' });
    const list = activeMembers(page);

    await expect(list.getByRole('listitem')).toHaveCount(6);
    await expect(entry(list, 'Bruno Lima')).toContainText('Gestor');
    await expect(page.getByRole('main').getByRole('button')).toHaveCount(0);
    await expect(page.getByRole('region', { name: 'Convites' })).toContainText(
      'Com o seu papel, você consulta a lista de membros.',
    );
    // The list of invitations would only be refused: it is not requested.
    expect(people.requests.map(({ resource }) => resource)).toEqual([
      '/members?status=ACTIVE&limit=25',
    ]);
    await expectAccessible(page);
    console.expectClean();
  });

  for (const [role, label] of [
    ['MEMBER', 'Membro'],
    ['VIEWER', 'Leitor'],
  ]) {
    test(`tells a ${label} plainly that the role does not read members, asking for nothing`, async ({
      page,
    }) => {
      const console = watchConsole(page);
      await signedInWith(page, { organizations: [{ ...AURORA, role }] });
      const people = await simulatePeople(page, AURORA.id);

      await page.goto(MEMBERS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Seu papel não dá acesso aos membros',
      );
      await expect(page.getByRole('main')).toContainText(`Seu papel aqui é ${label}.`);
      // Who reads what, as the matrix has it: a gestor reads the members and not the invitations.
      await expect(page.getByRole('main')).toContainText(
        'a lista de membros é de quem é proprietário, administrador ou gestor, e os convites, de quem é proprietário ou administrador',
      );
      await expect(page.getByRole('link', { name: 'Voltar à visão geral' })).toHaveAttribute(
        'href',
        `/overview?organization=${AURORA.id}`,
      );
      // The sections of the organization are the ones this role has, and none is marked: the
      // page on screen is not one of them.
      const nav = page.getByRole('navigation', { name: 'Seções da organização' });
      await expect(nav.getByRole('link')).toHaveText(['Visão geral', 'Projetos']);
      await expect(nav.locator('[aria-current]')).toHaveCount(0);
      expect(people.requests).toEqual([]);
      await expectAccessible(page);
      console.expectClean();
    });
  }

  test('shows the suspension of the organization without asking for its people', async ({
    page,
  }) => {
    await signedInWith(page);
    const people = await simulatePeople(page, VERTICE.id);

    await page.goto(`/members?organization=${VERTICE.id}`);

    await expect(page.getByRole('heading', { level: 1 })).toHaveText(
      `${VERTICE.name} está suspensa`,
    );
    await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toBeHidden();
    expect(people.requests).toEqual([]);
    await expectAccessible(page);
  });

  for (const [what, address] of [
    [
      'an organization of somebody else',
      '/members?organization=00000000-0000-4000-8000-000000000000',
    ],
    ['no organization', '/members'],
    ['something that is no identifier', '/members?organization=../../session'],
  ]) {
    test(`answers "not found" for an address that names ${what}, asking for nothing`, async ({
      page,
    }) => {
      await signedInWith(page);
      const asked = [];
      page.on('request', (request) => {
        const { pathname } = new URL(request.url());
        if (/\/organizations\/.+/.test(pathname)) {
          asked.push(pathname);
        }
      });

      await page.goto(address);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      expect(asked).toEqual([]);
    });
  }

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());
    const people = await simulatePeople(page, AURORA.id);

    await page.goto(MEMBERS);

    await expect(page).toHaveURL('/');
    expect(people.requests).toEqual([]);
  });

  test('tells a person whose session ended why they are back at the entry page', async ({
    page,
  }) => {
    await answerSession(page, sessionExpired());

    await page.goto(MEMBERS);

    await expect(page).toHaveURL('/?session=expired');
  });

  // --------------------------------------------------------------------------- the two lists

  test('shows the removed members in a view of their own, with nothing to do to them', async ({
    page,
  }) => {
    const people = await openAs(page);

    // A real choice between two options, named as a group.
    await expect(page.getByRole('group', { name: 'Situação dos membros' })).toBeVisible();
    await page.getByText('Removidos', { exact: true }).click();

    const removed = page.getByRole('list', { name: 'Membros removidos' });
    await expect(removed.getByRole('listitem')).toHaveCount(1);
    // The application no longer answers the name of a removed member: the entry says so, and the
    // view explains it instead of leaving it to look like a fault.
    const gone = entry(removed, 'Pessoa removida (final ae05)');
    await expect(gone).toContainText('Entrou em 13 de dez. de 2026 · Saiu em 17 de jan. de 2027');
    await expect(gone).toContainText('Membro');
    await expect(page.getByRole('region', { name: 'Pessoas da organização' })).toContainText(
      'O Nexus deixa de exibir o nome de quem foi removido',
    );
    await expect(removed.getByRole('button')).toHaveCount(0);
    await expect(activeMembers(page)).toHaveCount(0);
    expect(people.requests.at(-1).resource).toBe('/members?status=REVOKED&limit=25');

    await page.getByText('Ativos', { exact: true }).click();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
    await expect(page.getByRole('radio', { name: 'Ativos' })).toBeChecked();
    // The explanation belongs to the view of the removed ones and leaves with it.
    await expect(page.getByRole('main')).not.toContainText('deixa de exibir o nome');
  });

  test('says so when nobody was removed', async ({ page }) => {
    await openAs(page, {
      state: { members: members().filter(({ status }) => status === 'ACTIVE') },
    });

    await page.getByText('Removidos', { exact: true }).click();

    await expect(page.getByRole('heading', { name: 'Ninguém foi removido' })).toBeVisible();
  });

  test('pages through a list longer than one page, one request per page', async ({ page }) => {
    const people = await openAs(page, { state: { members: manyMembers(), invitations: [] } });
    const list = activeMembers(page);
    const paging = page.getByRole('navigation', { name: 'Páginas: Membros ativos' });

    await expect(list.getByRole('listitem')).toHaveCount(25);
    await expect(paging.getByRole('button', { name: 'Anterior' })).toBeDisabled();

    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(list.getByRole('listitem')).toHaveCount(5);
    await expect(entry(list, 'Pessoa 26')).toBeVisible();
    await expect(paging.getByRole('button', { name: 'Próxima' })).toBeDisabled();

    await paging.getByRole('button', { name: 'Anterior' }).click();
    await expect(list.getByRole('listitem')).toHaveCount(25);
    expect(
      people.requests.map(({ resource }) => resource).filter((path) => path.startsWith('/members')),
    ).toEqual([
      '/members?status=ACTIVE&limit=25',
      '/members?status=ACTIVE&limit=25&cursor=c25',
      '/members?status=ACTIVE&limit=25',
    ]);
    // A list with nothing in it says what to do next.
    await expect(page.getByRole('heading', { name: 'Nenhum convite criado' })).toBeVisible();
  });

  test('keeps the invitations when the members fail to load, and reads them when asked again', async ({
    page,
  }) => {
    await signedInWith(page);
    const people = await simulatePeople(page, AURORA.id);
    people.refuseNext('GET', '/members', problem(503, 'platform.dependency_unavailable'));

    await page.goto(MEMBERS);

    const members = page.getByRole('region', { name: 'Pessoas da organização' });
    await expect(members.getByRole('alert')).toContainText('Código de suporte');
    await expect(invitationList(page).getByRole('listitem')).toHaveCount(5);
    await expectAccessible(page);

    await members.getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
  });

  test('shows the refusal when the role changed since the page was opened', async ({ page }) => {
    await signedInWith(page);
    const people = await simulatePeople(page, AURORA.id);
    people.refuseNext('GET', '/invitations', problem(403, 'authorization.permission_denied'));

    await page.goto(MEMBERS);

    await expect(page.getByRole('region', { name: 'Convites' }).getByRole('alert')).toContainText(
      'Você não tem permissão para isso',
    );
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
  });

  test('writes names and addresses as text, whatever they contain', async ({ page }) => {
    const markup = '<img src=x onerror="window.nxInjected=1"><b>Ana</b>';
    const console = watchConsole(page);
    await openAs(page, {
      state: {
        members: members().map((member) =>
          member.identityId === ANA.identityId ? { ...member, displayName: markup } : member,
        ),
        invitations: invitations().map((invitation, index) =>
          index === 0 ? { ...invitation, email: `${markup}@example.com` } : invitation,
        ),
      },
    });

    await expect(entry(activeMembers(page), markup)).toBeVisible();
    await expect(entry(invitationList(page), `${markup}@example.com`)).toBeVisible();
    // The name also reaches the title of a dialog and the name of a button.
    await page.getByRole('button', { name: `Alterar papel de ${markup}` }).click();
    await expect(dialog(page).getByRole('heading')).toHaveText(`Alterar o papel de ${markup}`);

    await expect(page.locator('main img, .modal img, main b, .modal b')).toHaveCount(0);
    expect(await page.evaluate(() => window.nxInjected)).toBeUndefined();
    console.expectClean();
  });

  // ------------------------------------------------------------------------- changing a role

  test.describe('changing a role', () => {
    test('says what else changes, saves once and reads the lists again', async ({ page }) => {
      const console = watchConsole(page);
      const people = await openAs(page);
      const before = people.requests.length;

      await page.getByRole('button', { name: 'Alterar papel de Ana Souza' }).click();

      const form = dialog(page);
      await expect(form).toHaveAccessibleName('Alterar o papel de Ana Souza');
      // The role in force is the one chosen and has the focus: Enter right away changes nothing.
      await expect(form.getByRole('radio', { name: 'Administrador' })).toBeChecked();
      await expect(form.getByRole('radio', { name: 'Administrador' })).toBeFocused();
      await expect(form.getByRole('radio')).toHaveCount(5);
      await expect(form.getByText('O que mais muda')).toHaveCount(0);

      await form.getByRole('radio', { name: 'Gestor' }).check();
      await expect(form.locator('.nx-consequences li')).toHaveText([
        'Os convites pendentes que esta pessoa emitiu são revogados.',
      ]);
      await form.getByRole('radio', { name: 'Leitor' }).check();
      await expect(form.locator('.nx-consequences li')).toHaveText([
        'Os convites pendentes que esta pessoa emitiu são revogados.',
        'As tarefas abertas atribuídas a esta pessoa em projetos ativos ficam sem responsável. Voltar a outro papel depois não as devolve.',
      ]);
      await expectAccessible(page);
      await form.getByRole('radio', { name: 'Proprietário' }).check();
      await expect(form.getByText('O que mais muda')).toHaveCount(0);

      await form.getByRole('radio', { name: 'Gestor' }).check();
      await form.getByRole('button', { name: 'Salvar papel' }).click();

      await expect(form).toHaveCount(0);
      await expect(toast(page, 'Papel alterado')).toContainText(
        'Ana Souza agora tem o papel de Gestor.',
      );
      await expect(entry(activeMembers(page), 'Ana Souza')).toContainText('Gestor');
      expect(people.changes()).toEqual([
        {
          method: 'PATCH',
          resource: `/members/${ANA.identityId}`,
          body: { role: 'MANAGER' },
          csrf: 'e2e-csrf-token',
        },
      ]);
      // Both lists are read again: a change of role may have revoked invitations. This one did:
      // the invitation Ana had issued is shown as revoked, with nothing left to do to it.
      expect(
        people.requests
          .slice(before + 1)
          .map(({ resource }) => resource)
          .sort(),
      ).toEqual(['/invitations?limit=25', '/members?status=ACTIVE&limit=25']);
      const issuedByAna = entry(invitationList(page), 'heitor.alves@example.com');
      await expect(issuedByAna).toContainText('Revogado');
      await expect(issuedByAna.getByRole('button')).toHaveCount(0);
      // The button that opened the dialog was redrawn: the focus rests on the list, not on the
      // top of the document.
      await expect(activeMembers(page)).toBeFocused();
      console.expectClean();
    });

    test('does not send a change to the role the person already has', async ({ page }) => {
      const people = await openAs(page);

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      await expect(dialog(page).getByRole('alert')).toContainText(
        'Este já é o papel atual. Escolha outro papel ou cancele.',
      );
      expect(people.changes()).toEqual([]);
      await expectAccessible(page);
    });

    for (const [how, close] of [
      ['Cancelar', (page) => dialog(page).getByRole('button', { name: 'Cancelar' }).click()],
      ['Escape', (page) => page.keyboard.press('Escape')],
      ['the close button', (page) => dialog(page).getByRole('button', { name: 'Fechar' }).click()],
    ]) {
      test(`changes nothing and gives the focus back when closed with ${how}`, async ({ page }) => {
        const people = await openAs(page);
        const before = people.requests.length;
        const opener = page.getByRole('button', { name: 'Alterar papel de Davi Rocha' });

        await opener.click();
        await dialog(page).getByRole('radio', { name: 'Leitor' }).check();
        await close(page);

        await expect(dialog(page)).toHaveCount(0);
        await expect(opener).toBeFocused();
        expect(people.requests).toHaveLength(before);
        await expect(entry(activeMembers(page), 'Davi Rocha')).toContainText('Membro');
      });
    }

    for (const [status, code, title, text] of [
      [
        409,
        'organization.last_owner',
        'A organização precisa de uma pessoa proprietária',
        'Hoje só há uma pessoa proprietária ativa.',
      ],
      [
        409,
        'organization.membership_already_revoked',
        'Esta pessoa já foi removida',
        'Nada foi alterado.',
      ],
      [404, 'organization.member_not_found', 'Não encontramos esta pessoa', 'Nada foi alterado.'],
      [409, 'organization.membership_changed_concurrently', 'Seu papel mudou durante a ação', ''],
      [400, 'organization.invalid_member_role', 'Papel não aceito', ''],
      [403, 'authorization.permission_denied', 'Você não tem permissão para isso', ''],
    ]) {
      test(`explains the refusal ${code} and reads the lists again when the dialog closes`, async ({
        page,
      }) => {
        const people = await openAs(page);
        people.refuseNext('PATCH', /^\/members\//, problem(status, code));

        await page.getByRole('button', { name: 'Alterar papel de Bruno Lima' }).click();
        await dialog(page).getByRole('radio', { name: 'Administrador' }).check();
        await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

        // Said in the dialog, which stays open with the choice the person made.
        await expect(dialog(page).getByRole('alert')).toContainText(title);
        await expect(dialog(page).getByRole('alert')).toContainText(text);
        // Nothing is claimed about the list behind: it is only read when the dialog closes.
        await expect(dialog(page).getByRole('alert')).not.toContainText('lista foi atualizada');
        await expect(dialog(page).getByRole('radio', { name: 'Administrador' })).toBeChecked();
        // Released: the person corrects the choice or leaves.
        await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toBeVisible();
        expect(people.changes()).toHaveLength(1);
        const before = people.requests.length;

        await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

        await expect(dialog(page)).toHaveCount(0);
        await expect
          .poll(() =>
            people.requests
              .slice(before)
              .map(({ resource }) => resource)
              .sort(),
          )
          .toEqual(['/invitations?limit=25', '/members?status=ACTIVE&limit=25']);
        await expect(entry(activeMembers(page), 'Bruno Lima')).toContainText('Proprietário');
      });
    }

    for (const [what, refusal] of [
      ['an error of the server', (route) => route.fulfill(problem(500, 'platform.internal_error'))],
      ['a connection that dropped', (route) => route.abort('connectionreset')],
    ]) {
      test(`never repeats a change that ended with ${what}`, async ({ page }) => {
        await signedInWith(page);
        const people = await simulatePeople(page, AURORA.id);
        let attempts = 0;
        await page.route(`**/organizations/${AURORA.id}/members/*`, (route) => {
          attempts += 1;
          return refusal(route);
        });
        await page.goto(MEMBERS);

        await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
        await dialog(page).getByRole('radio', { name: 'Membro' }).check();
        await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

        await expect(dialog(page).getByRole('alert')).toContainText(
          'Não foi possível confirmar a ação',
        );
        await expect(dialog(page).getByRole('alert')).toContainText(
          'não sabemos se a alteração foi salva',
        );
        expect(attempts).toBe(1);

        // Closing reads the lists again, which is how the person finds out what happened.
        const before = people.requests.length;
        await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
        await expect.poll(() => people.requests.length).toBe(before + 2);
        expect(attempts).toBe(1);
      });
    }

    test('starts the page over with the new role when the person changes their own', async ({
      page,
    }) => {
      const state = { role: 'OWNER' };
      await answerSession(page, { json: SESSION });
      await page.route('**/app/api/v1/organizations', (route) =>
        route.fulfill({ json: { items: [{ ...AURORA, role: state.role }] } }),
      );
      const withOwner = members().map((member) =>
        member.identityId === ANA.identityId ? { ...member, role: 'OWNER' } : member,
      );
      const people = await simulatePeople(page, AURORA.id, { members: withOwner });
      await page.goto(MEMBERS);

      await entry(activeMembers(page), 'Bruno Lima')
        .getByRole('button', { name: 'Alterar papel' })
        .click();
      await expect(dialog(page)).toHaveAccessibleName('Alterar o seu papel');
      await dialog(page).getByRole('radio', { name: 'Administrador' }).check();
      await expect(dialog(page).locator('.nx-consequences li')).toHaveText([
        'Os convites pendentes para o papel de proprietário que você emitiu são revogados.',
        'Você está mudando o seu próprio papel: a mudança vale na hora, e só quem tiver autoridade para isso poderá desfazê-la.',
      ]);
      state.role = 'ADMIN';
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      // The page is read again from the start: what it offers is what an administrador may do.
      await expect(entry(activeMembers(page), 'Bruno Lima')).toContainText('Administrador');
      await expect(entry(activeMembers(page), 'Ana Souza').getByRole('button')).toHaveCount(0);
      await expect(page).toHaveURL(MEMBERS);
      expect(people.changes()).toEqual([
        {
          method: 'PATCH',
          resource: `/members/${BRUNO.identityId}`,
          body: { role: 'ADMIN' },
          csrf: 'e2e-csrf-token',
        },
      ]);
    });

    test('leaves for the overview when the own new role no longer reads members', async ({
      page,
    }) => {
      const state = { role: 'OWNER' };
      await answerSession(page, { json: SESSION });
      await page.route('**/app/api/v1/organizations', (route) =>
        route.fulfill({ json: { items: [{ ...AURORA, role: state.role }] } }),
      );
      await page.route(`**/app/api/v1/organizations/${AURORA.id}`, (route) =>
        route.fulfill({ json: { ...AURORA, role: state.role }, headers: { ETag: '"2.e2e"' } }),
      );
      await simulatePeople(page, AURORA.id);
      await page.goto(MEMBERS);

      await entry(activeMembers(page), 'Bruno Lima')
        .getByRole('button', { name: 'Alterar papel' })
        .click();
      await dialog(page).getByRole('radio', { name: 'Leitor' }).check();
      state.role = 'VIEWER';
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      await expect(page).toHaveURL(`/overview?organization=${AURORA.id}`);
      await expect(page.getByRole('region', { name: 'Seu papel' })).toContainText('Leitor');
    });

    test('shows the suspension when the organization is suspended while the dialog is open', async ({
      page,
    }) => {
      const people = await openAs(page);
      people.refuseNext('PATCH', /^\/members\//, problem(403, 'tenant.suspended'));
      const before = people.requests.length;

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.locator('.nx-people')).toHaveCount(0);
      // The button that opened the dialog left with the lists: the focus goes to the content of
      // the page, where the suspension is read, and no section of the organization is offered.
      await expect(page.getByRole('main')).toBeFocused();
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
      // Nothing else is asked of an organization that accepts no operation.
      expect(people.requests).toHaveLength(before + 1);
      // The title of the document stops naming an organization the page no longer shows.
      await expect(page).toHaveTitle('Membros · Nexus');
    });

    /**
     * The answer is shown in the dialog and nowhere else, and a change cannot be called back: a
     * dialog closed while the request is on its way would take the answer with it.
     */
    test('cannot be left while the change is on its way, and then says what happened', async ({
      page,
      isMobile,
    }) => {
      const people = await openAs(page);
      const held = people.hold('PATCH', /^\/members\//);

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      await expect(dialog(page).getByRole('button', { name: 'Salvar papel' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Cancelar' })).toBeDisabled();
      await expectCannotBeLeft(page, isMobile);
      await expect.poll(() => people.changes()).toHaveLength(1);
      // The lists behind are not read while the dialog is there.
      const before = people.requests.length;
      held.release();

      await expect(toast(page, 'Papel alterado')).toContainText(
        'Carla Mendes agora tem o papel de Membro.',
      );
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(entry(activeMembers(page), 'Carla Mendes')).toContainText('Membro');
      expect(people.changes()).toHaveLength(1);
      expect(people.requests).toHaveLength(before + 2);
    });

    test('says that the session ended, inside the dialog, and reads nothing again', async ({
      page,
    }) => {
      const people = await openAs(page);
      people.refuseNext('PATCH', /^\/members\//, sessionExpired());

      await page.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
      await dialog(page).getByRole('radio', { name: 'Membro' }).check();
      await dialog(page).getByRole('button', { name: 'Salvar papel' }).click();

      // One notice, of the page, drawn inside the dialog that is open; the form adds none.
      await expect(dialog(page)).toContainText('Sua sessão terminou');
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(dialog(page).locator('form [role="alert"]')).toHaveCount(0);
      await expect(dialog(page).getByRole('radio', { name: 'Membro' })).toBeChecked();
      const before = people.requests.length;

      // Nothing was changed and nothing can be read without a session: closing asks for nothing.
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(entry(activeMembers(page), 'Carla Mendes')).toContainText('Gestor');
      expect(people.requests).toHaveLength(before);
    });
  });

  // ---------------------------------------------------------------------- removing a member

  test.describe('removing a member', () => {
    test('asks first, saying what the removal brings, and removes once', async ({ page }) => {
      const console = watchConsole(page);
      const people = await openAs(page);

      await page.getByRole('button', { name: 'Remover Davi Rocha' }).click();

      const question = dialog(page);
      await expect(question).toHaveAccessibleName('Remover Davi Rocha?');
      await expect(question).toContainText('sai dos projetos de que participa');
      // Wider than the role of leitor: every task, the done ones and the ones of archived
      // projects included, loses this assignee.
      await expect(question).toContainText(
        'todas as tarefas atribuídas a ela ficam sem responsável, inclusive as concluídas',
      );
      await expect(question).toContainText('os convites pendentes que ela emitiu são revogados');
      // The safe answer has the focus.
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expectAccessible(page);
      expect(people.changes()).toEqual([]);

      await question.getByRole('button', { name: 'Remover da organização' }).click();

      await expect(toast(page, 'Pessoa removida')).toContainText(
        `Davi Rocha não participa mais de ${AURORA.name}.`,
      );
      await expect(activeMembers(page).getByRole('listitem')).toHaveCount(5);
      await expect(entry(activeMembers(page), 'Davi Rocha')).toHaveCount(0);
      expect(people.changes()).toEqual([
        {
          method: 'DELETE',
          resource: `/members/${DAVI.identityId}`,
          body: null,
          csrf: 'e2e-csrf-token',
        },
      ]);
      await expect(activeMembers(page)).toBeFocused();

      // The person is now among the removed ones.
      await page.getByText('Removidos', { exact: true }).click();
      await expect(
        page.getByRole('list', { name: 'Membros removidos' }).getByRole('listitem'),
      ).toHaveCount(2);
      console.expectClean();
    });

    test('removes nobody when the question is answered with no', async ({ page }) => {
      const people = await openAs(page);
      const opener = page.getByRole('button', { name: 'Remover Elisa Prado' });

      await opener.click();
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(dialog(page)).toHaveCount(0);
      await expect(opener).toBeFocused();
      expect(people.changes()).toEqual([]);
    });

    test('keeps the button of the entry busy, unable to start another removal, until the answer', async ({
      page,
    }) => {
      const people = await openAs(page);
      const held = people.hold('DELETE', /^\/members\//);
      const button = page.getByRole('button', { name: `Remover ${CARLA.displayName}` });

      await button.click();
      await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();

      // A disabled button starts nothing, by click or by key: that is what is asserted here. A
      // second request is not attempted because the browser would not even deliver the click.
      await expect(button).toBeDisabled();
      await expect(button).toHaveAttribute('aria-busy', 'true');
      held.release();

      await expect(toast(page, 'Pessoa removida')).toBeVisible();
      expect(people.changes()).toHaveLength(1);
    });

    test('shows as revoked the invitations the removed person had issued', async ({ page }) => {
      await openAs(page);
      const issuedByAna = entry(invitationList(page), 'heitor.alves@example.com');
      await expect(issuedByAna).toContainText('Pendente');

      await page.getByRole('button', { name: 'Remover Ana Souza' }).click();
      await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();

      await expect(toast(page, 'Pessoa removida')).toBeVisible();
      await expect(issuedByAna).toContainText('Revogado');
      await expect(issuedByAna.getByRole('button')).toHaveCount(0);
      // The invitations of somebody else are untouched.
      await expect(entry(invitationList(page), 'gabriela.nunes@example.com')).toContainText(
        'Pendente',
      );
    });

    test('says that the session ended and leaves both lists as they are', async ({ page }) => {
      const people = await openAs(page);
      people.refuseNext('DELETE', /^\/members\//, sessionExpired());

      await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
      await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();

      await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toBeVisible();
      // One notice and nothing over it; nothing was removed and nothing is read without a
      // session, so the lists the person was looking at stay.
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
      await expect(invitationList(page).getByRole('listitem')).toHaveCount(5);
      expect(
        people.requests.map(({ method }) => method).filter((method) => method === 'GET'),
      ).toHaveLength(2);
      expect(people.changes()).toHaveLength(1);
    });

    test('stays on the page, with the reason, when leaving the organization is refused', async ({
      page,
    }) => {
      const people = await openAs(page);
      people.refuseNext('DELETE', /^\/members\//, problem(409, 'organization.last_owner'));

      await page.getByRole('button', { name: 'Sair da organização' }).click();
      await dialog(page).getByRole('button', { name: 'Sair da organização' }).click();

      const refusal = toast(page, 'A organização precisa de uma pessoa proprietária');
      // Written to be true of the person's own entry too.
      await expect(refusal).toContainText(
        'Hoje só há uma pessoa proprietária ativa. Dê o papel de proprietário a outra pessoa antes de continuar.',
      );
      await expect(page).toHaveURL(MEMBERS);
      await expect(entry(activeMembers(page), 'Bruno Lima')).toContainText('Proprietário');
      expect(people.changes()).toHaveLength(1);
    });

    for (const [status, code, title] of [
      [409, 'organization.last_owner', 'A organização precisa de uma pessoa proprietária'],
      [409, 'organization.membership_already_revoked', 'Esta pessoa já foi removida'],
      [404, 'organization.member_not_found', 'Não encontramos esta pessoa'],
      [409, 'organization.membership_changed_concurrently', 'Seu papel mudou durante a ação'],
      [403, 'authorization.permission_denied', 'Você não tem permissão para isso'],
      [500, 'platform.internal_error', 'Não foi possível confirmar a ação'],
    ]) {
      test(`explains the refusal ${code} and reads the lists again`, async ({ page }) => {
        const people = await openAs(page);
        people.refuseNext('DELETE', /^\/members\//, problem(status, code));

        await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
        const before = people.requests.length;
        await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();

        // An error stays on screen until the person dismisses it.
        await expect(toast(page, title)).toBeVisible();
        await expect(page.locator('.toast[role="alert"]')).toHaveCount(1);
        // The same texts answer a change of role: none speaks of "a removal before yours".
        await expect(toast(page, title)).not.toContainText('concluiu a remoção');
        await expect
          .poll(() =>
            people.requests
              .slice(before)
              .map(({ method, resource }) => `${method} ${resource}`)
              .sort(),
          )
          .toEqual([
            `DELETE /members/${ELISA.identityId}`,
            'GET /invitations?limit=25',
            'GET /members?status=ACTIVE&limit=25',
          ]);
        await expect(entry(activeMembers(page), 'Elisa Prado')).toBeVisible();
        // The list was redrawn under the button that was pressed: the focus stays in it.
        await expect(activeMembers(page)).toBeFocused();
      });
    }

    test('says "leave" for the own entry and goes to the organizations afterwards', async ({
      page,
    }) => {
      const withOwner = members().map((member) =>
        member.identityId === ANA.identityId ? { ...member, role: 'OWNER' } : member,
      );
      const people = await openAs(page, { state: { members: withOwner } });

      await page.getByRole('button', { name: 'Sair da organização' }).click();
      await expect(dialog(page)).toHaveAccessibleName(`Sair de ${AURORA.name}?`);
      await expect(dialog(page)).toContainText('Você perde o acesso a esta organização agora');
      await dialog(page).getByRole('button', { name: 'Sair da organização' }).click();

      await expect(page).toHaveURL('/organizations');
      expect(people.changes().map(({ method, resource }) => `${method} ${resource}`)).toEqual([
        `DELETE /members/${BRUNO.identityId}`,
      ]);
    });

    test('offers no change to an entry whose identifier is not one', async ({ page }) => {
      await openAs(page, {
        state: {
          members: members().map((member) =>
            member.identityId === UNNAMED.identityId
              ? { ...member, identityId: `../invitations/${invitations()[0].id}` }
              : member,
          ),
        },
      });

      const odd = entry(activeMembers(page), 'Pessoa sem nome');
      await expect(odd).toBeVisible();
      await expect(odd.getByRole('button')).toHaveCount(0);
    });
  });

  // ------------------------------------------------------------------------------- inviting

  test.describe('inviting a person', () => {
    const LINK = (baseURL) => `${baseURL}/invitation#token=${INVITATION_TOKEN}`;

    /** Fills and sends the creation form. */
    async function invite(page, { email = 'lia.moraes@example.com', role } = {}) {
      await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
      await dialog(page).getByLabel('E-mail da pessoa').fill(email);
      if (role) {
        await dialog(page).getByRole('radio', { name: role }).check();
      }
      await dialog(page).getByRole('button', { name: 'Criar convite' }).click();
    }

    test('creates the invitation and shows its link once, in a dialog that cannot close by accident', async ({
      page,
      context,
      baseURL,
      isMobile,
    }) => {
      const console = watchConsole(page);
      await context.grantPermissions(['clipboard-read', 'clipboard-write']);
      const people = await openAs(page);

      await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
      const form = dialog(page);
      await expect(form).toHaveAccessibleName('Convidar pessoa');
      await expect(form.getByLabel('E-mail da pessoa')).toBeFocused();
      // The role most people get is the one chosen; no role with more authority by default.
      await expect(form.getByRole('radio', { name: 'Membro' })).toBeChecked();
      await expect(form).toContainText('O Nexus não envia e-mail.');
      await expectAccessible(page);

      await form.getByLabel('E-mail da pessoa').fill('  Lia.Moraes@Example.com ');
      await form.getByRole('radio', { name: 'Gestor' }).check();
      await form.getByRole('button', { name: 'Criar convite' }).click();

      const created = dialog(page);
      await expect(created).toHaveAccessibleName('Convite criado');
      await expect(created.getByLabel('Link do convite')).toHaveValue(LINK(baseURL));
      await expect(created).toContainText('Ele aparece somente agora');
      // The limit with its hour: the link is refused from that instant on.
      await expect(created).toContainText('O link vale até 27 de jan. de 2027, 09:00.');
      // The address as the backend keeps it, which is the one the person signs in with.
      await expect(created).toContainText(
        'precisa entrar no Nexus com o e-mail lia.moraes@example.com, já verificado',
      );
      await expect(created.getByRole('button', { name: 'Copiar link' })).toBeFocused();
      await expectAccessible(page);
      expect(people.changes()).toEqual([
        {
          method: 'POST',
          resource: '/invitations',
          // Trimmed and otherwise as typed: the backend is what normalizes an address.
          body: { email: 'Lia.Moraes@Example.com', role: 'MANAGER' },
          csrf: 'e2e-csrf-token',
        },
      ]);

      // Nothing closes it but the control that says the link was copied.
      await expectCannotBeLeft(page, isMobile);
      await expect(created.getByLabel('Link do convite')).toHaveValue(LINK(baseURL));

      await created.getByRole('button', { name: 'Copiar link' }).click();
      await expect(created.getByRole('button', { name: 'Link copiado' })).toBeVisible();
      await expect(created.getByRole('status')).toHaveText(
        'Link copiado. Cole na mensagem para a pessoa convidada.',
      );
      expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(LINK(baseURL));

      // The token is in the dialog and nowhere else the browser keeps things.
      const kept = await page.evaluate(() => ({
        local: JSON.stringify(localStorage),
        session: JSON.stringify(sessionStorage),
        cookies: document.cookie,
        address: window.location.href,
        toasts: document.querySelector('.nx-toast-region')?.textContent ?? '',
      }));
      expect(JSON.stringify(kept)).not.toContain(INVITATION_TOKEN);

      await created.getByRole('button', { name: 'Já copiei o link' }).click();

      // The dialog leaves the document when its closing transition ends, and the link with it.
      await expect(page.locator('.modal')).toHaveCount(0);
      // Once closed, the link is gone from the page, and the list shows the new invitation.
      expect(await page.content()).not.toContain(INVITATION_TOKEN);
      await expect(invitationList(page).getByRole('listitem')).toHaveCount(6);
      await expect(entry(invitationList(page), 'lia.moraes@example.com')).toContainText('Gestor');
      await expect(page.getByRole('button', { name: 'Convidar pessoa' }).first()).toBeFocused();
      expect(people.changes()).toHaveLength(1);
      console.expectClean();
    });

    /**
     * The link exists only in the answer to the creation and is shown only in this dialog. Closed
     * while the request is on its way, the dialog would leave behind an invitation nobody can
     * deliver.
     */
    test('cannot be left while the invitation is being created, so its link is never lost', async ({
      page,
      baseURL,
      isMobile,
    }) => {
      const people = await openAs(page);
      const held = people.hold('POST', '/invitations');

      await invite(page);

      await expect(dialog(page).getByRole('button', { name: 'Criar convite' })).toBeDisabled();
      await expect(dialog(page).getByRole('button', { name: 'Cancelar' })).toBeDisabled();
      await expectCannotBeLeft(page, isMobile);
      held.release();

      await expect(dialog(page)).toHaveAccessibleName('Convite criado');
      await expect(dialog(page).getByLabel('Link do convite')).toHaveValue(LINK(baseURL));
      // Still not to be left by accident: only by the control that says the link was copied.
      await expectCannotBeLeft(page, isMobile);
      expect(people.changes()).toHaveLength(1);
    });

    test('selects the link and says how to copy it when the clipboard is not available', async ({
      page,
      baseURL,
    }) => {
      await page.addInitScript(() => {
        Object.defineProperty(navigator, 'clipboard', {
          value: { writeText: () => Promise.reject(new DOMException('denied', 'NotAllowedError')) },
        });
      });
      await openAs(page);
      await invite(page);

      await dialog(page).getByRole('button', { name: 'Copiar link' }).click();

      await expect(dialog(page).getByRole('status')).toContainText(
        'Não foi possível copiar automaticamente. O link está selecionado',
      );
      const field = dialog(page).getByLabel('Link do convite');
      await expect(field).toBeFocused();
      expect(
        await field.evaluate((input) =>
          input.value.slice(input.selectionStart, input.selectionEnd),
        ),
      ).toBe(LINK(baseURL));
      // The button does not claim a copy that did not happen.
      await expect(dialog(page).getByRole('button', { name: 'Copiar link' })).toBeVisible();
    });

    test('sends the address without the invisible spaces a paste brings around it', async ({
      page,
    }) => {
      const people = await openAs(page);

      // A no-break space is what a copy from a table or a message leaves around an address. The
      // browser strips ordinary spaces from an e-mail field by itself, and not this one.
      await invite(page, { email: '\u00a0lia.moraes@example.com\u00a0' });

      await expect(dialog(page).getByRole('heading', { name: 'Convite criado' })).toBeVisible();
      expect(people.changes()).toHaveLength(1);
      expect(people.changes()[0].body.email).toBe('lia.moraes@example.com');
    });

    for (const email of ['', 'lia', 'lia@', 'lia@example', 'lia moraes@example.com']) {
      test(`asks for a valid address instead of sending "${email}"`, async ({ page }) => {
        const people = await openAs(page);

        await invite(page, { email });

        const field = dialog(page).getByLabel('E-mail da pessoa');
        await expect(field).toHaveAttribute('aria-invalid', 'true');
        await expect(dialog(page)).toContainText(
          'Informe um e-mail válido, como nome@empresa.com.',
        );
        await expect(field).toBeFocused();
        expect(people.changes()).toEqual([]);
      });
    }

    for (const [status, code, text] of [
      [409, 'invitation.already_pending', 'Já existe um convite pendente para este e-mail.'],
      [400, 'invitation.invalid_email', 'Informe um e-mail válido, como nome@empresa.com.'],
    ]) {
      test(`points at the address for the refusal ${code}`, async ({ page }) => {
        const people = await openAs(page);
        people.refuseNext('POST', '/invitations', problem(status, code));

        await invite(page, { email: 'gabriela.nunes@example.com' });

        const field = dialog(page).getByLabel('E-mail da pessoa');
        await expect(field).toHaveAttribute('aria-invalid', 'true');
        await expect(dialog(page)).toContainText(text);
        // What was typed is kept for the correction.
        await expect(field).toHaveValue('gabriela.nunes@example.com');
        await expect(dialog(page)).toHaveAccessibleName('Convidar pessoa');
        await expectAccessible(page);
      });
    }

    for (const [status, code, title, text] of [
      [409, 'organization.membership_changed_concurrently', 'Seu papel mudou durante a ação', ''],
      [400, 'organization.invalid_member_role', 'Papel não aceito', ''],
      [403, 'authorization.permission_denied', 'Você não tem permissão para isso', ''],
      // The wait the server asked for is said with its number.
      [
        429,
        'request.rate_limited',
        'Muitas tentativas em pouco tempo',
        'Aguarde 30 segundos e tente novamente.',
      ],
    ]) {
      test(`explains the refusal ${code} above the form`, async ({ page }) => {
        const people = await openAs(page);
        people.refuseNext('POST', '/invitations', {
          ...problem(status, code),
          headers: {
            'Retry-After': '30',
            'X-Correlation-Id': 'c0ffee00-0000-4000-8000-000000000000',
          },
        });

        await invite(page);

        const alert = dialog(page).getByRole('alert');
        await expect(alert).toContainText(title);
        await expect(alert).toContainText(text);
        await expect(dialog(page).getByLabel('E-mail da pessoa')).toHaveValue(
          'lia.moraes@example.com',
        );
        expect(people.changes()).toHaveLength(1);
      });
    }

    for (const [what, answer] of [
      ['an error of the server', problem(500, 'platform.internal_error')],
      ['an answer without the token', { status: 201, json: { email: 'lia.moraes@example.com' } }],
      [
        'an answer whose token is not one',
        { status: 201, json: { email: 'lia.moraes@example.com', token: 'javascript:alert(1)' } },
      ],
    ]) {
      test(`reports a creation that ended with ${what} as unknown, and never repeats it`, async ({
        page,
      }) => {
        const people = await openAs(page);
        people.refuseNext('POST', '/invitations', answer);

        await invite(page);

        await expect(dialog(page).getByRole('alert')).toContainText(
          'Não foi possível confirmar a ação',
        );
        // No link is shown that was not built from a token.
        await expect(dialog(page).getByLabel('Link do convite')).toHaveCount(0);
        expect(people.changes()).toHaveLength(1);

        // The invitation may exist: closing reads the list, where it would be found and revoked.
        const before = people.requests.length;
        await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
        await expect.poll(() => people.requests.length).toBe(before + 2);
        expect(people.changes()).toHaveLength(1);
      });
    }

    test('reports a creation whose connection dropped as unknown, and never repeats it', async ({
      page,
    }) => {
      await signedInWith(page);
      const people = await simulatePeople(page, AURORA.id);
      let attempts = 0;
      await page.route(`**/organizations/${AURORA.id}/invitations`, (route) => {
        if (route.request().method() !== 'POST') {
          return route.fallback();
        }
        attempts += 1;
        return route.abort('connectionreset');
      });
      await page.goto(MEMBERS);

      await invite(page);

      await expect(dialog(page).getByRole('alert')).toContainText(
        'não sabemos se a alteração foi salva',
      );
      await expect(dialog(page).getByLabel('Link do convite')).toHaveCount(0);
      expect(attempts).toBe(1);

      // The invitation may exist: closing reads the lists, where it would be found and revoked.
      const before = people.requests.length;
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect.poll(() => people.requests.length).toBe(before + 2);
      expect(attempts).toBe(1);
    });

    test('starts from the empty list, with the same form', async ({ page }) => {
      await openAs(page, { state: { invitations: [] } });
      const empty = page.getByRole('region', { name: 'Convites' });
      await expect(empty.getByRole('heading', { name: 'Nenhum convite criado' })).toBeVisible();

      await empty.getByRole('button', { name: 'Convidar pessoa' }).click();
      await dialog(page).getByLabel('E-mail da pessoa').fill('lia.moraes@example.com');
      await dialog(page).getByRole('button', { name: 'Criar convite' }).click();
      await dialog(page).getByRole('button', { name: 'Já copiei o link' }).click();

      // The button that opened the dialog went away with the empty state: the focus rests on the
      // list that took its place.
      await expect(invitationList(page).getByRole('listitem')).toHaveCount(1);
      await expect(invitationList(page)).toBeFocused();
    });

    test('keeps the keyboard inside the dialog', async ({ page, isMobile }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      await openAs(page);
      await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
      await expect(dialog(page).getByLabel('E-mail da pessoa')).toBeFocused();

      // Two rounds. After the last control the focus leaves the document for the browser's own
      // interface (the active element is then the body) and comes back into the dialog: what must
      // never happen is a control of the page behind receiving it.
      const visited = [];
      for (let press = 0; press < 12; press += 1) {
        await page.keyboard.press('Tab');
        visited.push(
          await page.evaluate(() => {
            const active = document.activeElement;
            if (active === document.body) {
              return 'browser';
            }
            return active?.closest('.modal') ? 'dialog' : 'page behind';
          }),
        );
      }

      expect(visited).not.toContain('page behind');
      expect(visited.filter((stop) => stop === 'dialog').length).toBeGreaterThan(8);
    });
  });

  // ------------------------------------------------------------------ revoking an invitation

  test.describe('revoking an invitation', () => {
    const PENDING = 'gabriela.nunes@example.com';
    const revoke = (page) => page.getByRole('button', { name: `Revogar o convite de ${PENDING}` });

    test('asks first and revokes once', async ({ page }) => {
      const console = watchConsole(page);
      const people = await openAs(page);

      await revoke(page).click();
      await expect(dialog(page)).toHaveAccessibleName('Revogar este convite?');
      await expect(dialog(page)).toContainText(
        `O link entregue a ${PENDING} deixa de funcionar agora.`,
      );
      await expectAccessible(page);
      await dialog(page).getByRole('button', { name: 'Revogar convite' }).click();

      await expect(toast(page, 'Convite revogado')).toContainText(
        `O link entregue a ${PENDING} não funciona mais.`,
      );
      const revoked = entry(invitationList(page), PENDING);
      await expect(revoked).toContainText('Revogado');
      await expect(revoked.getByRole('button')).toHaveCount(0);
      expect(people.changes()).toEqual([
        {
          method: 'DELETE',
          resource: `/invitations/${invitations()[0].id}`,
          body: null,
          csrf: 'e2e-csrf-token',
        },
      ]);
      await expect(invitationList(page)).toBeFocused();
      console.expectClean();
    });

    test('revokes nothing when the question is answered with no', async ({ page }) => {
      const people = await openAs(page);

      await revoke(page).click();
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();

      await expect(revoke(page)).toBeFocused();
      expect(people.changes()).toEqual([]);
    });

    for (const [status, code, title, text] of [
      [
        409,
        'invitation.not_pending',
        'Este convite não está mais pendente',
        'Ele já foi aceito, revogado ou venceu. Nada foi alterado.',
      ],
      [
        404,
        'invitation.not_found',
        'Não encontramos este convite',
        'Ele não está entre os convites desta organização. Nada foi alterado.',
      ],
      [409, 'organization.membership_changed_concurrently', 'Seu papel mudou durante a ação', ''],
      [403, 'authorization.permission_denied', 'Você não tem permissão para isso', ''],
    ]) {
      test(`explains the refusal ${code} and reads the lists again`, async ({ page }) => {
        const people = await openAs(page);
        people.refuseNext('DELETE', /^\/invitations\//, problem(status, code));

        await revoke(page).click();
        const before = people.requests.length;
        await dialog(page).getByRole('button', { name: 'Revogar convite' }).click();

        await expect(toast(page, title)).toContainText(text);
        await expect.poll(() => people.requests.length).toBe(before + 3);
        expect(people.changes()).toHaveLength(1);
      });
    }

    test('shows the suspension when the organization was suspended meanwhile', async ({ page }) => {
      const people = await openAs(page);
      people.refuseNext('DELETE', /^\/invitations\//, problem(403, 'tenant.suspended'));

      await revoke(page).click();
      await dialog(page).getByRole('button', { name: 'Revogar convite' }).click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.toast')).toHaveCount(0);
      // The button that was pressed is gone with the list: the focus is not left on the document.
      await expect(page.getByRole('main')).toBeFocused();
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
    });
  });

  // ---------------------------------------------- an organization that stops being shown

  /**
   * The organization may be suspended, or the person removed from it, while the page is open. A
   * read of a list is as likely to find that out as a change, and the page then shows the state
   * itself instead of an error inside a list of an organization that is no longer there.
   */
  test.describe('finding out from a list that the organization cannot be shown', () => {
    test('shows "not found" when the view of the removed members is refused', async ({ page }) => {
      const people = await openAs(page);
      people.refuseNext('GET', '/members', problem(404, 'tenant.not_found'));

      await page.getByText('Removidos', { exact: true }).click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      await expect(page.locator('.nx-people, .nx-paged-list')).toHaveCount(0);
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
      await expect(page).toHaveTitle('Membros · Nexus');
      // Nothing more is asked of an organization that is not the person's.
      const asked = people.requests.length;
      await expect(page.getByRole('main')).toBeVisible();
      expect(people.requests).toHaveLength(asked);
    });

    test('shows the suspension when the next page is refused', async ({ page }) => {
      const people = await openAs(page, { state: { members: manyMembers() } });
      people.refuseNext('GET', '/members', problem(403, 'tenant.suspended'));

      await page
        .getByRole('navigation', { name: 'Páginas: Membros ativos' })
        .getByRole('button', { name: 'Próxima' })
        .click();

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      // Not an error over a list that stayed: the lists are gone and nothing is said twice.
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(page.locator('.nx-people, .nx-paged-list')).toHaveCount(0);
      // The button that was pressed left with the list: the focus goes to the content.
      await expect(page.getByRole('main')).toBeFocused();
    });

    test('shows the suspension once when both lists are refused as the page opens', async ({
      page,
    }) => {
      await signedInWith(page);
      const people = await simulatePeople(page, AURORA.id);
      people.refuseNext('GET', '/members', problem(403, 'tenant.suspended'));
      people.refuseNext('GET', '/invitations', problem(403, 'tenant.suspended'));

      await page.goto(MEMBERS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.getByRole('heading', { level: 1 })).toHaveCount(1);
      await expect(page.locator('.nx-paged-list')).toHaveCount(0);
      expect(people.requests).toHaveLength(2);
    });

    test('shows the suspension when only the invitations find it', async ({ page }) => {
      await signedInWith(page);
      const people = await simulatePeople(page, AURORA.id);
      people.refuseNext('GET', '/invitations', problem(403, 'tenant.suspended'));

      await page.goto(MEMBERS);

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      // The members that had been read leave with the rest: nothing of the organization stays.
      await expect(page.locator('.nx-people, .nx-paged-list')).toHaveCount(0);
      await expect(page.getByRole('alert')).toHaveCount(1);
    });

    /**
     * A change cannot be called back. One that ends after the page left the organization still
     * says what it did, and asks the organization for nothing: there are no lists to bring up to
     * date anymore.
     */
    test('asks nothing more when a change in flight ends after the page left', async ({ page }) => {
      const people = await openAs(page);
      const held = people.hold('DELETE', /^\/members\//);
      people.refuseNext('GET', '/members', problem(404, 'tenant.not_found'));

      await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
      await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();
      await expect(page.getByRole('button', { name: 'Remover Elisa Prado' })).toBeDisabled();
      await page.getByText('Removidos', { exact: true }).click();
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
      const asked = people.requests.length;
      held.release();

      await expect(toast(page, 'Pessoa removida')).toBeVisible();
      expect(people.requests).toHaveLength(asked);
      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        'Não encontramos esta organização',
      );
    });
  });

  test('keeps the page on screen and says so when the next page cannot be read', async ({
    page,
  }) => {
    const people = await openAs(page, { state: { members: manyMembers(), invitations: [] } });
    people.refuseNext('GET', '/members', problem(503, 'platform.dependency_unavailable'));
    const paging = page.getByRole('navigation', { name: 'Páginas: Membros ativos' });

    await paging.getByRole('button', { name: 'Próxima' }).click();

    await expect(toast(page, 'Serviço temporariamente indisponível')).toBeVisible();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(25);
    await expect(entry(activeMembers(page), 'Pessoa 01')).toBeVisible();
    // The move can be asked again, and then succeeds.
    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(5);
  });

  // ----------------------------------------------------------------- keyboard and assistive

  /**
   * A dialog takes the focus only once it is on screen. A second Enter before that, on a button
   * that still had the focus, opened a second dialog over the first: two backdrops, and a focus
   * trap that held neither.
   */
  for (const opener of ['Convidar pessoa', 'Alterar papel de Davi Rocha', 'Remover Davi Rocha']) {
    test(`opens one dialog however many times Enter is pressed on "${opener}"`, async ({
      page,
      isMobile,
    }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      const people = await openAs(page);

      await page.getByRole('button', { name: opener }).first().focus();
      await page.keyboard.press('Enter');
      await page.keyboard.press('Enter');
      await page.keyboard.press('Space');

      await expect(dialog(page)).toBeVisible();
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(page.locator('.modal-backdrop')).toHaveCount(1);
      // And nothing was sent by the keys that arrived while it opened.
      expect(people.changes()).toEqual([]);

      // Closed, it gives the focus back to the button it took it from. The dialog takes the
      // focus when it has finished opening, and Bootstrap ignores Escape until then.
      await expect(page.locator('.modal :focus')).toHaveCount(1);
      await page.keyboard.press('Escape');
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(page.getByRole('button', { name: opener }).first()).toBeFocused();
    });
  }

  test('moves between the two views of the members with the arrow keys', async ({
    page,
    isMobile,
  }) => {
    test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
    await openAs(page);

    await page.getByRole('radio', { name: 'Ativos' }).focus();
    await page.keyboard.press('ArrowRight');

    await expect(page.getByRole('radio', { name: 'Removidos' })).toBeChecked();
    await expect(page.getByRole('radio', { name: 'Removidos' })).toBeFocused();
    await expect(page.getByRole('list', { name: 'Membros removidos' })).toBeVisible();

    await page.keyboard.press('ArrowLeft');
    await expect(page.getByRole('radio', { name: 'Ativos' })).toBeChecked();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
  });

  /**
   * The surface of the chosen option differs from the track by a shade. What marks it is an edge
   * the other option does not have, with at least 3:1 against what is on both sides of it.
   */
  test('marks the view on screen with an edge, not with a shade alone', async ({ page }) => {
    await openAs(page);

    const measured = await page.evaluate(() => {
      const channels = (color) => color.match(/[\d.]+/g).map(Number);
      const luminance = (color) => {
        const [red, green, blue] = channels(color)
          .slice(0, 3)
          .map((channel) => {
            const value = channel / 255;
            return value <= 0.04045 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
          });
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
      };
      // A color that is not opaque is no edge at all: it counts as no contrast.
      const opaque = (color) => (channels(color)[3] ?? 1) === 1;
      const contrast = (one, other) => {
        if (!opaque(one) || !opaque(other)) {
          return 1;
        }
        const [light, dark] = [luminance(one), luminance(other)].sort((a, b) => b - a);
        return (light + 0.05) / (dark + 0.05);
      };
      const option = (name) =>
        getComputedStyle(
          [...document.querySelectorAll('.nx-segmented__option')].find(
            (label) => label.textContent.trim() === name,
          ),
        );
      const track = getComputedStyle(document.querySelector('.nx-segmented')).backgroundColor;
      const chosen = option('Ativos');
      const other = option('Removidos');
      return {
        edgeAgainstTrack: contrast(chosen.borderTopColor, track),
        edgeAgainstSurface: contrast(chosen.borderTopColor, chosen.backgroundColor),
        edgeWidth: chosen.borderTopWidth,
        // Fully transparent: the other option has room for an edge and shows none.
        otherEdge: other.borderTopColor,
        sameSize: chosen.height === other.height,
      };
    });

    expect(measured.edgeAgainstTrack).toBeGreaterThanOrEqual(3);
    expect(measured.edgeAgainstSurface).toBeGreaterThanOrEqual(3);
    expect(measured.edgeWidth).toBe('1px');
    expect(measured.otherEdge).toBe('rgba(0, 0, 0, 0)');
    expect(measured.sameSize).toBe(true);
  });

  /**
   * The page draws inside a region that announces what arrives in it. The lists are redrawn after
   * every change, filter and page move, and would be read aloud whole each time: they opt out, and
   * what matters is announced by a status, an alert or a notice.
   */
  test('keeps the redraws of the lists out of the live region of the page', async ({ page }) => {
    await openAs(page);
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
    await expect(invitationList(page).getByRole('listitem')).toHaveCount(5);

    const announced = await page
      .locator('.nx-people')
      .evaluateAll((lists) =>
        lists.map((list) => list.closest('[aria-live]').getAttribute('aria-live')),
      );

    expect(announced).toEqual(['off', 'off']);
  });

  // ------------------------------------------------------------------- the whole page, again

  test('asks only for the organization of the address, whatever is done on the page', async ({
    page,
  }) => {
    const asked = new Set();
    page.on('request', (request) => {
      const match = new URL(request.url()).pathname.match(/\/app\/api\/v1\/organizations\/([^/]+)/);
      if (match) {
        asked.add(match[1]);
      }
    });
    await openAs(page);

    await page.getByText('Removidos', { exact: true }).click();
    await expect(page.getByRole('list', { name: 'Membros removidos' })).toBeVisible();
    await page.getByText('Ativos', { exact: true }).click();
    await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
    await dialog(page).getByRole('button', { name: 'Remover da organização' }).click();
    await expect(toast(page, 'Pessoa removida')).toBeVisible();

    expect([...asked]).toEqual([AURORA.id]);
  });

  test('has no automatically detectable accessibility problem', async ({ page }) => {
    await openAs(page);
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
    await expect(invitationList(page).getByRole('listitem')).toHaveCount(5);

    await expectAccessible(page);

    await page.getByText('Removidos', { exact: true }).click();
    await expect(page.getByRole('list', { name: 'Membros removidos' })).toBeVisible();
    await expectAccessible(page);
  });

  test('names every button of the lists so that two are never the same', async ({ page }) => {
    await openAs(page);
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(6);
    await expect(invitationList(page).getByRole('listitem')).toHaveCount(5);

    const names = await page
      .getByRole('main')
      .getByRole('button')
      .evaluateAll((buttons) =>
        buttons
          .filter((button) => button.checkVisibility())
          .map((button) => button.getAttribute('aria-label') ?? button.textContent.trim()),
      );

    // The person's own entry has the two buttons that need no name of a person.
    expect(names.filter((name) => name === 'Alterar papel de Bruno Lima')).toHaveLength(1);
    expect(new Set(names).size).toBe(names.length);
    expect(names).toContain('Remover Ana Souza');
  });
});
