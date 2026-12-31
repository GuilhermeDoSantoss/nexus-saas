/**
 * Os membros e os convites de uma organização (`/members?organization=<id>`): o que cada papel
 * recebe, as duas listas com os seus estados, e toda alteração que a página faz, com as recusas que
 * o contrato define. O backend é simulado e guarda estado entre as requisições
 * (tests/e2e/support/people.js), então uma lista lida depois de uma alteração mostra essa
 * alteração.
 *
 * O que estes testes não provam é que o backend aplica as regras que a tela descreve; isso é
 * provado pelas suítes do próprio backend e, de ponta a ponta, por
 * tests/e2e/runtime/members.spec.js.
 */
import { expectAccessible } from '../support/accessibility.js';
import {
  AURORA,
  INVITATION_TOKEN,
  LUME,
  SESSION,
  VERTICE,
  answerSession,
  problem,
  sessionExpired,
  signedInWith,
  signedOut,
  withCsrfCookie,
} from '../support/backend.js';
import { watchConsole } from '../support/console.js';
import { pressToClose, waitUntilOpen } from '../support/dialogs.js';
import { simulateOverview } from '../support/overview.js';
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
import { expect, test } from '../support/test.js';

const MEMBERS = `/members?organization=${AURORA.id}`;

/** Os nomes das pessoas da lista na tela, em ordem. */
const namesIn = (list) => list.locator('.nx-people__name > span:first-child').allTextContents();

/** O item de uma pessoa ou de um convite. */
const entry = (list, text) => list.getByRole('listitem').filter({ hasText: text });

/**
 * Abre a página como quem está com a sessão aberta, com um papel na organização dos testes.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {string} [options.role] o papel de quem está com a sessão aberta
 * @param {object} [options.state] os membros e os convites do backend simulado
 * @returns {Promise<Awaited<ReturnType<typeof simulatePeople>>>} o backend simulado
 */
async function openAs(page, { role = 'OWNER', state = {} } = {}) {
  await signedInWith(page, { organizations: [{ ...AURORA, role }, LUME, VERTICE] });
  const people = await simulatePeople(page, AURORA.id, { members: members(role), ...state });
  await page.goto(MEMBERS);
  await expect(page.getByRole('heading', { level: 1, name: 'Membros' })).toBeVisible();
  // O título aparece antes das listas: um cenário que conta requisições, ou lê o que está na tela,
  // começa quando a primeira leitura de cada uma terminou.
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return people;
}

const activeMembers = (page) => page.getByRole('list', { name: 'Membros ativos' });
const invitationList = (page) => page.getByRole('list', { name: 'Convites' });
const dialog = (page) => page.getByRole('dialog');
const toast = (page, title) => page.locator('.toast').filter({ hasText: title });

/**
 * Confere que um diálogo que não pode ser deixado continua lá depois de tentados todos os jeitos de
 * deixá-lo. O Bootstrap retira a classe `show` no instante em que um diálogo começa a fechar; ela
 * ainda estar lá logo depois das tentativas é um veredito, e não questão de tempo.
 */
async function expectCannotBeLeft(page, isMobile) {
  await expect(dialog(page).getByRole('button', { name: 'Fechar' })).toBeHidden();
  await page.keyboard.press('Escape');
  if (!isMobile) {
    // Fora do diálogo, no fundo.
    await page.mouse.click(5, 5);
  }
  await expect(page.locator('.modal')).toHaveClass(/\bshow\b/);
  await expect(page.locator('.modal')).toHaveCount(1);
}

/** Trinta membros, uma página e um pouco: o bastante para a lista oferecer uma segunda. */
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

  // ----------------------------------------------------------------------------- o que um papel vê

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
    // O item da própria pessoa é marcado, e diz por extenso o que o segundo botão dele faz.
    const own = entry(list, 'Bruno Lima');
    await expect(own).toContainText('Você');
    await expect(own).toContainText('Proprietário');
    await expect(own).toContainText('Entrou em 11 de dez. de 2026');
    await expect(own.getByRole('button', { name: 'Sair da organização' })).toBeVisible();
    // Um proprietário altera e remove qualquer um, inclusive o outro proprietário.
    await expect(list.getByRole('button', { name: /^Alterar papel/ })).toHaveCount(6);
    await expect(list.getByRole('button', { name: /^Remover / })).toHaveCount(5);
    await expect(entry(list, 'Elisa Prado')).toContainText('Leitor');

    const invited = invitationList(page);
    await expect(invited.getByRole('listitem')).toHaveCount(5);
    const pending = entry(invited, 'gabriela.nunes@example.com');
    await expect(pending).toContainText('Membro');
    await expect(pending).toContainText('Pendente');
    await expect(pending).toContainText(
      // Com a hora, no relógio da pessoa: o convite é recusado a partir desse instante, não do fim
      // desse dia.
      'Criado em 19 de jan. de 2027 por você · Vence em 26 de jan. de 2027, 09:00',
    );
    // Emitido por outra pessoa: o contrato não dá nome, e a página não inventa um.
    await expect(entry(invited, 'heitor.alves@example.com')).not.toContainText('por você');
    await expect(entry(invited, 'iris.campos@example.com')).toContainText('Aceito');
    await expect(entry(invited, 'joao.pires@example.com')).toContainText('Revogado');
    // Passado da validade e nunca aceito: nomeado assim, com o dia em que deixou de valer.
    const expired = entry(invited, 'karina.dias@example.com');
    await expect(expired).toContainText('Vencido');
    await expect(expired).toContainText('Venceu em 12 de jan. de 2027');
    // Só o que ainda está pendente pode ser revogado.
    await expect(invited.getByRole('button', { name: /^Revogar/ })).toHaveCount(2);
    await expect(page.getByRole('main')).toContainText('O Nexus não envia e-mail');

    // Uma requisição por lista, com o tamanho de página do produto, e nada mais.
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
    await simulateOverview(page, AURORA);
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

    // A proprietária é listada e não pode ser alterada.
    await expect(entry(list, 'Ana Souza')).toContainText('Proprietário');
    await expect(entry(list, 'Ana Souza').getByRole('button')).toHaveCount(0);
    await expect(entry(list, 'Carla Mendes').getByRole('button')).toHaveCount(2);

    // O papel de proprietário não está entre os que um administrador concede.
    await list.getByRole('button', { name: 'Alterar papel de Carla Mendes' }).click();
    await expect(dialog(page).getByRole('radio')).toHaveCount(4);
    await expect(dialog(page).getByRole('radio', { name: 'Proprietário' })).toHaveCount(0);
    await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
    await expect(dialog(page)).toHaveCount(0);

    // Nem o convite que o concede pode ser revogado, ou criado.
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
    // A lista de convites só seria recusada: ela não é pedida.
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
      // Quem lê o quê, como está na matriz: um gestor lê os membros e não os convites.
      await expect(page.getByRole('main')).toContainText(
        'a lista de membros é de quem é proprietário, administrador ou gestor, e os convites, de quem é proprietário ou administrador',
      );
      await expect(page.getByRole('link', { name: 'Voltar à visão geral' })).toHaveAttribute(
        'href',
        `/overview?organization=${AURORA.id}`,
      );
      // As seções da organização são as que este papel tem, e nenhuma está marcada: a página na
      // tela não é uma delas.
      const nav = page.getByRole('navigation', { name: 'Seções da organização' });
      await expect(nav.getByRole('link')).toHaveText(['Visão geral', 'Projetos', 'Plano']);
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

  // -------------------------------------------------------------------------------- as duas listas

  test('shows the removed members in a view of their own, with nothing to do to them', async ({
    page,
  }) => {
    const people = await openAs(page);

    // Uma escolha de verdade entre duas opções, nomeada como um grupo.
    await expect(page.getByRole('group', { name: 'Situação dos membros' })).toBeVisible();
    await page.getByText('Removidos', { exact: true }).click();

    const removed = page.getByRole('list', { name: 'Membros removidos' });
    await expect(removed.getByRole('listitem')).toHaveCount(1);
    // A aplicação não responde mais o nome de um membro removido: o item diz isso, e a visão
    // explica, em vez de deixar parecer um defeito.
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
    // A explicação pertence à visão dos removidos e sai com ela.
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
    // Uma lista sem nada diz o que fazer a seguir.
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
    // O nome também chega ao título de um diálogo e ao nome de um botão.
    await page.getByRole('button', { name: `Alterar papel de ${markup}` }).click();
    await expect(dialog(page).getByRole('heading')).toHaveText(`Alterar o papel de ${markup}`);

    await expect(page.locator('main img, .modal img, main b, .modal b')).toHaveCount(0);
    expect(await page.evaluate(() => window.nxInjected)).toBeUndefined();
    console.expectClean();
  });

  // ------------------------------------------------------------------------------ mudança de papel

  test.describe('changing a role', () => {
    test('says what else changes, saves once and reads the lists again', async ({ page }) => {
      const console = watchConsole(page);
      const people = await openAs(page);
      const before = people.requests.length;

      await page.getByRole('button', { name: 'Alterar papel de Ana Souza' }).click();

      const form = dialog(page);
      await expect(form).toHaveAccessibleName('Alterar o papel de Ana Souza');
      // O papel em vigor é o escolhido e tem o foco: um Enter logo de saída não muda nada.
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
      // As duas listas são lidas de novo: uma mudança de papel pode ter revogado convites. Esta
      // revogou: o convite que Ana tinha emitido aparece como revogado, sem nada mais a fazer com
      // ele.
      expect(
        people.requests
          .slice(before + 1)
          .map(({ resource }) => resource)
          .sort(),
      ).toEqual(['/invitations?limit=25', '/members?status=ACTIVE&limit=25']);
      const issuedByAna = entry(invitationList(page), 'heitor.alves@example.com');
      await expect(issuedByAna).toContainText('Revogado');
      await expect(issuedByAna.getByRole('button')).toHaveCount(0);
      // O botão que abriu o diálogo foi redesenhado: o foco fica na lista, e não no topo do
      // documento.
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
      [
        'Escape',
        async (page) => {
          await waitUntilOpen(dialog(page));
          await page.keyboard.press('Escape');
        },
      ],
      ['the close button', (page) => pressToClose(dialog(page), 'Fechar')],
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

        // Dito no diálogo, que continua aberto com a escolha que a pessoa fez.
        await expect(dialog(page).getByRole('alert')).toContainText(title);
        await expect(dialog(page).getByRole('alert')).toContainText(text);
        // Nada se afirma sobre a lista atrás: ela só é lida quando o diálogo fecha.
        await expect(dialog(page).getByRole('alert')).not.toContainText('lista foi atualizada');
        await expect(dialog(page).getByRole('radio', { name: 'Administrador' })).toBeChecked();
        // Liberado: a pessoa corrige a escolha ou sai.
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

        // O papel é lido antes da mensagem: ela diz o que o servidor tem agora.
        await expect(dialog(page).getByRole('alert')).toContainText(
          'O papel não foi alterado até agora',
        );
        expect(attempts).toBe(1);

        // Fechar lê as listas de novo: o que ficou atrás do diálogo também é posto em dia.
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

      // A página é lida de novo desde o início: o que ela oferece é o que um administrador pode
      // fazer.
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
      await simulatePeople(page, AURORA.id);
      await simulateOverview(page, { ...AURORA, role: 'VIEWER' });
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
      // O botão que abriu o diálogo saiu com as listas: o foco vai para o conteúdo da página, onde
      // se lê a suspensão, e nenhuma seção da organização é oferecida.
      await expect(page.getByRole('main')).toBeFocused();
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
      // Nada mais é pedido a uma organização que não aceita operação.
      expect(people.requests).toHaveLength(before + 1);
      // O título do documento deixa de nomear uma organização que a página não mostra mais.
      await expect(page).toHaveTitle('Membros · Nexus');
    });

    /**
     * A resposta aparece no diálogo e em mais nenhum lugar, e uma alteração não pode ser desfeita
     * no caminho: um diálogo fechado com a requisição em andamento levaria a resposta junto.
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
      // As listas atrás não são lidas enquanto o diálogo está lá.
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

      // Um aviso, da página, desenhado dentro do diálogo que está aberto; o formulário não
      // acrescenta outro.
      await expect(dialog(page)).toContainText('Sua sessão terminou');
      await expect(page.locator('.modal')).toHaveCount(1);
      await expect(dialog(page).locator('form [role="alert"]')).toHaveCount(0);
      await expect(dialog(page).getByRole('radio', { name: 'Membro' })).toBeChecked();
      const before = people.requests.length;

      // Nada foi alterado e nada pode ser lido sem sessão: fechar não pede nada.
      await dialog(page).getByRole('button', { name: 'Cancelar' }).click();
      await expect(page.locator('.modal')).toHaveCount(0);
      await expect(entry(activeMembers(page), 'Carla Mendes')).toContainText('Gestor');
      expect(people.requests).toHaveLength(before);
    });
  });

  // -------------------------------------------------------------------------- remoção de um membro

  test.describe('removing a member', () => {
    test('asks first, saying what the removal brings, and removes once', async ({ page }) => {
      const console = watchConsole(page);
      const people = await openAs(page);

      await page.getByRole('button', { name: 'Remover Davi Rocha' }).click();

      const question = dialog(page);
      await expect(question).toHaveAccessibleName('Remover Davi Rocha?');
      await expect(question).toContainText('sai dos projetos de que participa');
      // Maior que a do papel de leitor: toda tarefa, inclusive as concluídas e as de projetos
      // arquivados, perde este responsável.
      await expect(question).toContainText(
        'todas as tarefas atribuídas a ela ficam sem responsável, inclusive as concluídas',
      );
      await expect(question).toContainText('os convites pendentes que ela emitiu são revogados');
      // A resposta segura tem o foco.
      await expect(question.getByRole('button', { name: 'Cancelar' })).toBeFocused();
      await expectAccessible(page);
      expect(people.changes()).toEqual([]);

      await pressToClose(question, 'Remover da organização');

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

      // A pessoa agora está entre os removidos.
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
      await pressToClose(dialog(page), 'Cancelar');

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
      await pressToClose(dialog(page), 'Remover da organização');

      // Um botão desabilitado não inicia nada, por clique ou por tecla: é isto que se confere aqui.
      // Uma segunda requisição não é tentada porque o navegador nem entregaria o clique.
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
      await pressToClose(dialog(page), 'Remover da organização');

      await expect(toast(page, 'Pessoa removida')).toBeVisible();
      await expect(issuedByAna).toContainText('Revogado');
      await expect(issuedByAna.getByRole('button')).toHaveCount(0);
      // Os convites de outra pessoa ficam como estavam.
      await expect(entry(invitationList(page), 'gabriela.nunes@example.com')).toContainText(
        'Pendente',
      );
    });

    test('says that the session ended and leaves both lists as they are', async ({ page }) => {
      const people = await openAs(page);
      people.refuseNext('DELETE', /^\/members\//, sessionExpired());

      await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
      await pressToClose(dialog(page), 'Remover da organização');

      await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toBeVisible();
      // Um aviso e nada sobre ele; nada foi removido e nada é lido sem sessão, então as listas que
      // a pessoa estava vendo ficam.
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
      await pressToClose(dialog(page), 'Sair da organização');

      const refusal = toast(page, 'A organização precisa de uma pessoa proprietária');
      // Escrito para ser verdade também sobre o item da própria pessoa.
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
      [500, 'platform.internal_error', 'Não foi possível confirmar o resultado da operação'],
    ]) {
      test(`explains the refusal ${code} and reads the lists again`, async ({ page }) => {
        const people = await openAs(page);
        people.refuseNext('DELETE', /^\/members\//, problem(status, code));

        await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
        const before = people.requests.length;
        await pressToClose(dialog(page), 'Remover da organização');

        // Um erro fica na tela até a pessoa dispensá-lo.
        await expect(toast(page, title)).toBeVisible();
        await expect(page.locator('.toast[role="alert"]')).toHaveCount(1);
        // Os mesmos textos respondem a uma mudança de papel: nenhum fala de "uma remoção antes da
        // sua".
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
        // A lista foi redesenhada embaixo do botão que foi pressionado: o foco fica nela.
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
      await pressToClose(dialog(page), 'Sair da organização');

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

  // --------------------------------------------------------------------------------------- convite

  test.describe('inviting a person', () => {
    const LINK = (baseURL) => `${baseURL}/invitation#token=${INVITATION_TOKEN}`;

    /** Preenche e envia o formulário de criação. */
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
      // O papel que a maioria recebe é o escolhido; nenhum com mais autoridade vem por padrão.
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
      // O limite com a hora: o link é recusado a partir desse instante.
      await expect(created).toContainText('O link vale até 27 de jan. de 2027, 09:00.');
      // O endereço como o backend o guarda, que é aquele com que a pessoa entra.
      await expect(created).toContainText(
        'precisa entrar no Nexus com o e-mail lia.moraes@example.com, já verificado',
      );
      await expect(created.getByRole('button', { name: 'Copiar link' })).toBeFocused();
      await expectAccessible(page);
      expect(people.changes()).toEqual([
        {
          method: 'POST',
          resource: '/invitations',
          // Aparado e, de resto, como digitado: quem normaliza um endereço é o backend.
          body: { email: 'Lia.Moraes@Example.com', role: 'MANAGER' },
          csrf: 'e2e-csrf-token',
        },
      ]);

      // Nada o fecha além do controle que diz que o link foi copiado.
      await expectCannotBeLeft(page, isMobile);
      await expect(created.getByLabel('Link do convite')).toHaveValue(LINK(baseURL));

      await created.getByRole('button', { name: 'Copiar link' }).click();
      await expect(created.getByRole('button', { name: 'Link copiado' })).toBeVisible();
      await expect(created.getByRole('status')).toHaveText(
        'Link copiado. Cole na mensagem para a pessoa convidada.',
      );
      expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(LINK(baseURL));

      // O token está no diálogo e em mais nenhum lugar em que o navegador guarda coisas.
      const kept = await page.evaluate(() => ({
        local: JSON.stringify(localStorage),
        session: JSON.stringify(sessionStorage),
        cookies: document.cookie,
        address: window.location.href,
        toasts: document.querySelector('.nx-toast-region')?.textContent ?? '',
      }));
      expect(JSON.stringify(kept)).not.toContain(INVITATION_TOKEN);

      await created.getByRole('button', { name: 'Já copiei o link' }).click();

      // O diálogo sai do documento quando a transição de fechamento termina, e o link com ele.
      await expect(page.locator('.modal')).toHaveCount(0);
      // Depois de fechado, o link não está mais na página, e a lista mostra o convite novo.
      expect(await page.content()).not.toContain(INVITATION_TOKEN);
      await expect(invitationList(page).getByRole('listitem')).toHaveCount(6);
      await expect(entry(invitationList(page), 'lia.moraes@example.com')).toContainText('Gestor');
      await expect(page.getByRole('button', { name: 'Convidar pessoa' }).first()).toBeFocused();
      expect(people.changes()).toHaveLength(1);
      console.expectClean();
    });

    /**
     * O link só existe na resposta da criação e só aparece neste diálogo. Fechado com a requisição
     * em andamento, o diálogo deixaria para trás um convite que ninguém pode entregar.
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
      // Ainda não pode ser deixado por acidente: só pelo controle que diz que o link foi copiado.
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
      // O botão não afirma uma cópia que não aconteceu.
      await expect(dialog(page).getByRole('button', { name: 'Copiar link' })).toBeVisible();
    });

    test('sends the address without the invisible spaces a paste brings around it', async ({
      page,
    }) => {
      const people = await openAs(page);

      // Um espaço não separável é o que uma cópia de tabela ou de mensagem deixa em volta de um
      // endereço. O navegador retira sozinho os espaços comuns de um campo de e-mail, e este não.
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
        // O que foi digitado fica para ser corrigido.
        await expect(field).toHaveValue('gabriela.nunes@example.com');
        await expect(dialog(page)).toHaveAccessibleName('Convidar pessoa');
        await expectAccessible(page);
      });
    }

    for (const [status, code, title, text] of [
      [409, 'organization.membership_changed_concurrently', 'Seu papel mudou durante a ação', ''],
      [400, 'organization.invalid_member_role', 'Papel não aceito', ''],
      [403, 'authorization.permission_denied', 'Você não tem permissão para isso', ''],
      // A espera que o servidor pediu é dita com o número dela.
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
          'O convite não aparece entre os mais recentes',
        );
        // Não aparece nenhum link que não tenha sido montado a partir de um token.
        await expect(dialog(page).getByLabel('Link do convite')).toHaveCount(0);
        expect(people.changes()).toHaveLength(1);

        // O convite pode existir: fechar lê a lista, onde ele seria encontrado e revogado.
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
        'O convite não aparece entre os mais recentes',
      );
      await expect(dialog(page).getByLabel('Link do convite')).toHaveCount(0);
      expect(attempts).toBe(1);

      // O convite pode existir: fechar lê as listas, onde ele seria encontrado e revogado.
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

      // O botão que abriu o diálogo sumiu com o estado vazio: o foco fica na lista que tomou o seu
      // lugar.
      await expect(invitationList(page).getByRole('listitem')).toHaveCount(1);
      await expect(invitationList(page)).toBeFocused();
    });

    test('keeps the keyboard inside the dialog', async ({ page, isMobile }) => {
      test.skip(isMobile, 'Keyboard navigation is exercised in the desktop project.');
      await openAs(page);
      await page.getByRole('button', { name: 'Convidar pessoa' }).first().click();
      await expect(dialog(page).getByLabel('E-mail da pessoa')).toBeFocused();

      // Duas voltas. Depois do último controle o foco sai do documento para a interface do próprio
      // navegador (o elemento ativo passa a ser o body) e volta para dentro do diálogo: o que nunca
      // pode acontecer é um controle da página atrás recebê-lo.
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

  // ----------------------------------------------------------------------- revogação de um convite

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
      await pressToClose(dialog(page), 'Revogar convite');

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
      await pressToClose(dialog(page), 'Cancelar');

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
        await pressToClose(dialog(page), 'Revogar convite');

        await expect(toast(page, title)).toContainText(text);
        await expect.poll(() => people.requests.length).toBe(before + 3);
        expect(people.changes()).toHaveLength(1);
      });
    }

    test('shows the suspension when the organization was suspended meanwhile', async ({ page }) => {
      const people = await openAs(page);
      people.refuseNext('DELETE', /^\/invitations\//, problem(403, 'tenant.suspended'));

      await revoke(page).click();
      await pressToClose(dialog(page), 'Revogar convite');

      await expect(page.getByRole('heading', { level: 1 })).toHaveText(
        `${AURORA.name} está suspensa`,
      );
      await expect(page.locator('.toast')).toHaveCount(0);
      // O botão que foi pressionado se foi com a lista: o foco não fica no documento.
      await expect(page.getByRole('main')).toBeFocused();
      await expect(page.getByRole('navigation', { name: 'Seções da organização' })).toHaveCount(0);
    });
  });

  // ----------------------------------------------------- uma organização que deixa de ser mostrada

  /**
   * A organização pode ser suspensa, ou a pessoa removida dela, com a página aberta. Uma leitura de
   * lista pode descobrir isso tanto quanto uma alteração, e a página então mostra o próprio estado,
   * em vez de um erro dentro da lista de uma organização que não está mais lá.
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
      // Nada mais é pedido a uma organização que não é da pessoa.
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
      // Não é um erro sobre uma lista que ficou: as listas se foram e nada é dito duas vezes.
      await expect(page.locator('.toast')).toHaveCount(0);
      await expect(page.locator('.nx-people, .nx-paged-list')).toHaveCount(0);
      // O botão que foi pressionado saiu com a lista: o foco vai para o conteúdo.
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
      // Os membros que tinham sido lidos saem com o resto: nada da organização fica.
      await expect(page.locator('.nx-people, .nx-paged-list')).toHaveCount(0);
      await expect(page.getByRole('alert')).toHaveCount(1);
    });

    /**
     * Uma alteração não pode ser desfeita no caminho. Uma que termina depois de a página ter
     * deixado a organização ainda diz o que fez, e não pede nada à organização: não há mais listas
     * a pôr em dia.
     */
    test('asks nothing more when a change in flight ends after the page left', async ({ page }) => {
      const people = await openAs(page);
      const held = people.hold('DELETE', /^\/members\//);
      people.refuseNext('GET', '/members', problem(404, 'tenant.not_found'));

      await page.getByRole('button', { name: 'Remover Elisa Prado' }).click();
      await pressToClose(dialog(page), 'Remover da organização');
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
    // A virada de página pode ser pedida de novo, e então funciona.
    await paging.getByRole('button', { name: 'Próxima' }).click();
    await expect(activeMembers(page).getByRole('listitem')).toHaveCount(5);
  });

  // ---------------------------------------------------------------- teclado e tecnologia assistiva

  /**
   * Um diálogo só recebe o foco quando está na tela. Um segundo Enter antes disso, em um botão que
   * ainda tinha o foco, abria um segundo diálogo sobre o primeiro: dois fundos, e um confinamento
   * de foco que não prendia nenhum dos dois.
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
      // E nada foi enviado pelas teclas que chegaram enquanto ele abria.
      expect(people.changes()).toEqual([]);

      // Fechado, ele devolve o foco ao botão de que o tirou. O diálogo recebe o foco quando termina
      // de abrir, e o Bootstrap ignora Escape até lá.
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
   * A superfície da opção escolhida difere da trilha por um tom. O que a marca é uma borda que a
   * outra opção não tem, com ao menos 3:1 contra o que está dos dois lados dela.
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
      // Uma cor que não é opaca não é borda nenhuma: conta como sem contraste.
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
        // Totalmente transparente: a outra opção tem lugar para uma borda e não mostra nenhuma.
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
   * A página desenha dentro de uma região que anuncia o que chega nela. As listas são redesenhadas
   * depois de cada alteração, filtro e virada de página, e seriam lidas em voz alta inteiras a cada
   * vez: elas ficam de fora, e o que importa é anunciado por um estado, um alerta ou um aviso.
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

  // --------------------------------------------------------------------- a página inteira, de novo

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
    await pressToClose(dialog(page), 'Remover da organização');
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

    // O item da própria pessoa tem os dois botões que não precisam do nome de ninguém.
    expect(names.filter((name) => name === 'Alterar papel de Bruno Lima')).toHaveLength(1);
    expect(new Set(names).size).toBe(names.length);
    expect(names).toContain('Remover Ana Souza');
  });
});
