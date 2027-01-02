/**
 * A trilha de auditoria de uma organização (`/audit?organization=<id>`): o que foi feito, por quem,
 * em que e quando, quem pode lê-la, os filtros e o histórico de um único item. As respostas do
 * backend são simuladas, filtros e cursores incluídos (tests/e2e/support/audit.js).
 */
import { expect, test } from '@playwright/test';
import { expectAccessible } from '../support/accessibility.js';
import { INVITATION_ID, TASK_ID, auditEvent, simulateAudit } from '../support/audit.js';
import {
  AURORA,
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
import { simulateOverview } from '../support/overview.js';
import { ANA, CARLA } from '../support/people.js';
import { ARCHIVE_ID, PORTAL_ID } from '../support/workspace.js';

/** O endereço da trilha de auditoria de uma organização, com o que mais ele nomeia. */
const auditOf = ({ id }, extra = {}) =>
  `/audit?${new URLSearchParams({ organization: id, ...extra })}`;

const heading = (page) => page.getByRole('heading', { level: 1 });
const nav = (page) => page.getByRole('navigation', { name: 'Seções da organização' });
const list = (page) => page.getByRole('list', { name: 'Eventos da organização' });
const items = (page) => page.locator('.nx-people__item');
const filters = (page) => page.getByRole('form', { name: 'Filtros do histórico' });
const resource = (page) => filters(page).getByLabel('Recurso');
const action = (page) => filters(page).getByLabel('Ação');
const from = (page) => filters(page).getByLabel('De', { exact: true });
const to = (page) => filters(page).getByLabel('Até');
const apply = (page) => filters(page).getByRole('button', { name: 'Filtrar' }).click();
const clear = (page) => filters(page).getByRole('button', { name: 'Limpar filtros' });
const itemNote = (page) => page.locator('.nx-note');

/** As frases na tela, em ordem. */
const sentences = (page) => page.locator('.nx-activity__text').allTextContents();

/**
 * Abre a página com o backend simulado e espera os eventos.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ role?: string, extra?: object, state?: object }} [options] o papel da pessoa, o que
 *   mais o endereço nomeia, e os eventos e as pessoas da organização
 */
async function openAudit(page, { role = 'OWNER', extra, state } = {}) {
  const organization = { ...AURORA, role };
  await signedInWith(page, { organizations: [organization, LUME, VERTICE] });
  const trail = await simulateAudit(page, organization, state);
  await page.goto(auditOf(AURORA, extra));
  await expect(heading(page)).toHaveText('Auditoria');
  await expect(page.locator('main .placeholder-glow')).toHaveCount(0);
  return trail;
}

/** Um instante como a página o escreve, calculado pelo navegador que o mostra. */
const written = (page, instant) =>
  page.evaluate(
    (value) =>
      new Intl.DateTimeFormat('pt-BR', {
        day: 'numeric',
        month: 'short',
        year: 'numeric',
        hour: '2-digit',
        minute: '2-digit',
      }).format(new Date(value)),
    instant,
  );

test.describe('audit trail', () => {
  test.beforeEach(async ({ context, baseURL }) => {
    await withCsrfCookie(context, baseURL);
  });

  test('says who did what, when and to which item, newest first', async ({ page }) => {
    const console = watchConsole(page);
    const trail = await openAudit(page);

    await expect(page).toHaveTitle(`Auditoria · ${AURORA.name} · Nexus`);
    expect(await sentences(page)).toEqual([
      'Você editou um projeto',
      'Davi Rocha concluiu uma tarefa',
      'Ana Souza adicionou uma pessoa a um projeto',
      'Você alterou o papel de uma pessoa, de Membro para Gestor',
      'Ana Souza convidou uma pessoa',
      'Ana Souza removeu uma pessoa da organização',
      'Pessoa (final 9da4) arquivou um projeto',
      'A equipe que opera o Nexus reativou a organização',
      'Você criou um projeto',
      'Você criou a organização',
    ]);
    // O item de cada um: uma pessoa pelo nome atual, qualquer outra coisa pelo fim do
    // identificador.
    for (const [index, item] of [
      'Projeto (final 0001)',
      'Tarefa (final c3d4)',
      'Participante: Carla Mendes (projeto final 0001)',
      'Membro: Carla Mendes',
      'Convite (final e5f6)',
      'Membro: Pessoa (final ae05)',
      'Projeto (final 0003)',
      'Organização',
    ].entries()) {
      const { occurredAt } = trail.events[index];
      await expect(items(page).nth(index).locator('time')).toHaveAttribute('datetime', occurredAt);
      await expect(items(page).nth(index).locator('.nx-meta-line')).toHaveText(
        `${await written(page, occurredAt)} · ${item}`,
      );
    }
    // Uma leitura da trilha, de uma página, e uma dos nomes. Nada mais é pedido.
    expect(trail.queries()).toEqual([{ limit: '25' }]);
    expect(trail.requests).toHaveLength(2);
    console.expectClean();
  });

  test('says that the plan began, ended and was interrupted, and nothing about payments', async ({
    page,
  }) => {
    const console = watchConsole(page);
    const period = 'e4000000-0000-4000-8000-00000000b7c8';
    const previous = 'e4000000-0000-4000-8000-00000000a1f0';
    const platform = { kind: 'SYSTEM', identityId: null, currentDisplayName: null };
    const operator = { kind: 'PLATFORM_OPERATOR', identityId: null, currentDisplayName: null };
    await openAudit(page, {
      state: {
        events: [
          auditEvent(1, 'subscription.suspended', 'subscription', period, operator),
          auditEvent(2, 'subscription.activated', 'subscription', period, platform),
          auditEvent(3, 'subscription.expired', 'subscription', previous, platform),
        ],
      },
    });

    expect(await sentences(page)).toEqual([
      'A equipe que opera o Nexus interrompeu o plano PRO',
      'O Nexus ativou o plano PRO',
      'O Nexus encerrou o plano PRO no fim do período',
    ]);
    // Dois períodos: o que terminou se distingue do que começou depois dele.
    await expect(items(page).locator('.nx-meta-line')).toContainText([
      'Plano (final b7c8)',
      'Plano (final b7c8)',
      'Plano (final a1f0)',
    ]);
    // Os eventos de um plano são poucos e o filtro mostra todos: não há histórico a que levar.
    await expect(items(page).getByRole('link')).toHaveCount(0);
    await expect(page.locator('main')).not.toContainText(/pagamento|cobrança|pix|cartão/i);
    console.expectClean();
  });

  test('is a section of the organization, reached from the navigation and kept in sight', async ({
    page,
  }) => {
    await openAudit(page);

    await expect(nav(page).getByRole('link')).toHaveText([
      'Visão geral',
      'Projetos',
      'Membros',
      'Plano',
      'Auditoria',
      'Configurações',
    ]);
    const current = nav(page).getByRole('link', { name: 'Auditoria' });
    await expect(current).toHaveAttribute('aria-current', 'page');
    // Em um celular a linha rola: a página na tela é a que precisa ser vista nela.
    await expect(current).toBeInViewport({ ratio: 1 });
    expect(await page.evaluate(() => window.scrollY)).toBe(0);
  });

  test('leads to the project of an event and to the history of its item', async ({ page }) => {
    await openAudit(page);

    const hrefs = async (index) =>
      items(page)
        .nth(index)
        .getByRole('link')
        .evaluateAll((links) => links.map((link) => link.getAttribute('href')));
    const project = (id) => `/project?organization=${AURORA.id}&project=${id}`;
    const history = (type, item) => auditOf(AURORA, { type, item });

    expect(await hrefs(0)).toEqual([project(PORTAL_ID), history('project', PORTAL_ID)]);
    expect(await hrefs(1)).toEqual([history('task', TASK_ID)]);
    expect(await hrefs(2)).toEqual([
      project(PORTAL_ID),
      history('project_member', `${PORTAL_ID}:${CARLA.identityId}`),
    ]);
    expect(await hrefs(3)).toEqual([history('membership', CARLA.identityId)]);
    expect(await hrefs(4)).toEqual([history('invitation', INVITATION_ID)]);
    expect(await hrefs(6)).toEqual([project(ARCHIVE_ID), history('project', ARCHIVE_ID)]);
    // A organização só tem a si mesma: o histórico dela é o filtro por tipo.
    expect(await hrefs(7)).toEqual([]);

    // As mesmas palavras levam a lugares diferentes: um leitor de tela é informado de qual.
    await expect(
      items(page)
        .nth(0)
        .getByRole('link', { name: 'Histórico deste projeto: Projeto (final 0001)' }),
    ).toBeVisible();
    await expect(
      items(page)
        .nth(6)
        .getByRole('link', { name: 'Histórico deste projeto: Projeto (final 0003)' }),
    ).toBeVisible();
  });

  test('says who reads it, whose names it shows and what it does not keep', async ({ page }) => {
    await openAudit(page);

    await expect(page.getByRole('region', { name: 'Histórico' })).toContainText(
      'Visível apenas para proprietários e administradores. Os nomes das pessoas são os atuais.',
    );
    await expect(page.getByRole('main')).toContainText(
      'A aplicação não altera nem apaga nenhum registro.',
    );
    // A página só lê: os filtros são os únicos controles dela.
    await expect(page.getByRole('main').getByRole('button')).toHaveText([
      'Filtrar',
      'Limpar filtros',
    ]);
  });

  test('is read by an administrador as by a proprietário', async ({ page }) => {
    await openAudit(page, { role: 'ADMIN' });

    await expect(items(page)).toHaveCount(10);
  });

  for (const [role, label] of [
    ['MANAGER', 'Gestor'],
    ['MEMBER', 'Membro'],
    ['VIEWER', 'Leitor'],
  ]) {
    test(`tells ${role} whose page it is, and asks for nothing`, async ({ page }) => {
      const organization = { ...AURORA, role };
      await signedInWith(page, { organizations: [organization] });
      const trail = await simulateAudit(page, organization);

      await page.goto(auditOf(AURORA));

      await expect(heading(page)).toHaveText('Seu papel não dá acesso à auditoria');
      await expect(page.getByRole('main')).toContainText(`Seu papel aqui é ${label}.`);
      await expect(page).toHaveTitle(`Auditoria · ${AURORA.name} · Nexus`);
      await expect(page.getByRole('link', { name: 'Voltar à visão geral' })).toHaveAttribute(
        'href',
        `/overview?organization=${AURORA.id}`,
      );
      await expect(nav(page).getByRole('link', { name: 'Auditoria' })).toHaveCount(0);
      await expect(nav(page).getByRole('link', { name: 'Configurações' })).toHaveCount(0);
      expect(trail.requests).toEqual([]);
      await expectAccessible(page);
    });
  }

  // ------------------------------------------------------------------------------------ os filtros

  test.describe('filters', () => {
    // O navegador destes testes está em São Paulo (playwright.config.js), três horas atrás do UTC,
    // e assim um período tomado como dias de UTC reprova aqui.

    test('ask for the type, the action and the days of the person, at once and only when applied', async ({
      page,
    }) => {
      const trail = await openAudit(page);

      await resource(page).selectOption({ label: 'Projetos' });
      await action(page).selectOption({ label: 'Projeto criado' });
      await from(page).fill('2027-01-01');
      await to(page).fill('2027-01-08');
      // Quatro campos mudaram e nada foi pedido ainda.
      expect(trail.queries()).toHaveLength(1);
      await apply(page);

      await expect(items(page)).toHaveCount(1);
      expect(await sentences(page)).toEqual(['Você criou um projeto']);
      expect(trail.queries().slice(1)).toEqual([
        {
          limit: '25',
          resourceType: 'project',
          action: 'project.created',
          from: '2027-01-01T03:00:00.000Z',
          to: '2027-01-09T03:00:00.000Z',
        },
      ]);
      const address = new URL(page.url()).searchParams;
      expect(Object.fromEntries(address)).toEqual({
        organization: AURORA.id,
        type: 'project',
        action: 'project.created',
        from: '2027-01-01',
        to: '2027-01-08',
      });
    });

    test('include the whole of the last day, and nothing of the next one', async ({ page }) => {
      const at = (instant, name) => ({
        ...auditEvent(0, 'project.created', 'project', PORTAL_ID, {
          kind: 'IDENTITY',
          identityId: ANA.identityId,
          currentDisplayName: name,
        }),
        occurredAt: instant,
      });
      await openAudit(page, {
        extra: { from: '2027-01-10', to: '2027-01-10' },
        state: {
          events: [
            at('2027-01-11T03:00:00Z', 'Depois da meia-noite'),
            at('2027-01-11T02:59:59Z', 'Último segundo'),
            at('2027-01-10T03:00:00Z', 'Primeiro segundo'),
            at('2027-01-10T02:59:59Z', 'Na véspera'),
          ],
        },
      });

      expect(await sentences(page)).toEqual([
        'Último segundo criou um projeto',
        'Primeiro segundo criou um projeto',
      ]);
    });

    test('survive a reload and are carried by the address', async ({ page }) => {
      const trail = await openAudit(page, {
        extra: { type: 'task', action: 'task.completed', from: '2027-01-02' },
      });

      await expect(resource(page)).toHaveValue('task');
      await expect(action(page)).toHaveValue('task.completed');
      await expect(from(page)).toHaveValue('2027-01-02');
      await expect(to(page)).toHaveValue('');
      expect(await sentences(page)).toEqual(['Davi Rocha concluiu uma tarefa']);

      await page.reload();
      await expect(items(page)).toHaveCount(1);

      const query = {
        limit: '25',
        resourceType: 'task',
        action: 'task.completed',
        from: '2027-01-02T03:00:00.000Z',
      };
      expect(trail.queries()).toEqual([query, query]);
    });

    test('take what the address should not have for no filter, and never send it', async ({
      page,
    }) => {
      const trail = await openAudit(page, {
        extra: {
          type: 'payment',
          action: "project.created' OR 1=1",
          item: '../../members',
          from: '2027-02-30',
          to: 'ontem',
        },
      });

      expect(trail.queries()).toEqual([{ limit: '25' }]);
      await expect(items(page)).toHaveCount(10);
      await expect(itemNote(page)).toBeHidden();
    });
  });

  test('offers only the actions of the type chosen', async ({ page }) => {
    await openAudit(page);
    await expect(action(page).locator('option')).toHaveCount(27);
    await action(page).selectOption({ label: 'Papel alterado' });

    await resource(page).selectOption({ label: 'Convites' });

    // Nem um campo vazio: a opção diz que são todas as ações de novo.
    await expect(action(page).locator('option:checked')).toHaveText('Todas as ações');
    await expect(action(page).locator('option')).toHaveText([
      'Todas as ações',
      'Convite criado',
      'Convite aceito',
      'Convite revogado',
      'Convite revogado automaticamente',
    ]);
  });

  test('refuses a period that ends before it starts, on the field, and asks for nothing', async ({
    page,
  }) => {
    const trail = await openAudit(page);
    await from(page).fill('2027-01-20');
    await to(page).fill('2027-01-10');

    await apply(page);

    await expect(filters(page)).toContainText('A data final vem antes da inicial.');
    await expect(to(page)).toBeFocused();
    await expect(to(page)).toHaveAccessibleDescription(/A data final vem antes da inicial\./);
    // Os eventos na tela ainda são os dos filtros em vigor.
    await expect(items(page)).toHaveCount(10);
    expect(trail.queries()).toHaveLength(1);
    expect(new URL(page.url()).searchParams.has('from')).toBe(false);
    await expectAccessible(page);

    await to(page).fill('2027-01-20');
    await apply(page);
    await expect(filters(page)).not.toContainText('A data final');
    await expect(items(page)).toHaveCount(3);
  });

  test('says that a date is incomplete instead of ignoring it', async ({ page, isMobile }) => {
    test.skip(isMobile, 'A date is typed part by part only with a keyboard.');
    const trail = await openAudit(page);
    await from(page).focus();
    await page.keyboard.type('12');

    await apply(page);

    await expect(filters(page)).toContainText('Complete a data, com dia, mês e ano');
    expect(trail.queries()).toHaveLength(1);
  });

  test('marks a refused field on its border, and not only by the icon and the message', async ({
    page,
  }) => {
    await openAudit(page);
    // A cor em que um campo se assenta: a mudança da borda é animada.
    const border = (field) =>
      field.evaluate(async (node) => {
        await Promise.all(node.getAnimations().map(({ finished }) => finished));
        return getComputedStyle(node).borderTopColor;
      });
    const resting = await border(to(page));
    await from(page).fill('2027-01-20');
    await to(page).fill('2027-01-10');
    await apply(page);
    await expect(to(page)).toHaveAttribute('aria-invalid', 'true');

    // Enquanto o campo tem o foco, e depois que ele saiu.
    const refused = await border(to(page));
    expect(refused).not.toBe(resting);
    expect(await border(from(page))).toBe(resting);
    await clear(page).focus();
    expect(await border(to(page))).toBe(refused);
  });

  test('says that nothing matches, and shows everything again from there', async ({ page }) => {
    await openAudit(page, { extra: { action: 'task.canceled' } });

    await expect(page.getByRole('main')).toContainText('Nenhum evento com estes filtros');
    await expect(list(page)).toHaveCount(0);
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Ver todos os eventos' }).click();

    await expect(items(page)).toHaveCount(10);
    await expect(action(page)).toHaveValue('');
    expect(new URL(page.url()).search).toBe(`?organization=${AURORA.id}`);
    // O botão sumiu: o foco repousa nos filtros, não no documento.
    await expect(resource(page)).toBeFocused();
  });

  test('leaves nothing marked as wrong when everything is shown again', async ({ page }) => {
    await openAudit(page, { extra: { action: 'task.canceled' } });
    await from(page).fill('2027-01-20');
    await to(page).fill('2027-01-10');
    await apply(page);
    await expect(to(page)).toHaveAttribute('aria-invalid', 'true');

    await page.getByRole('button', { name: 'Ver todos os eventos' }).click();

    await expect(items(page)).toHaveCount(10);
    await expect(to(page)).toHaveValue('');
    await expect(to(page)).not.toHaveAttribute('aria-invalid', 'true');
    await expect(filters(page)).not.toContainText('A data final vem antes da inicial.');
  });

  test('clears the filters from the form, keeping the focus on the button', async ({ page }) => {
    await openAudit(page, { extra: { type: 'invitation', to: '2027-01-31' } });
    await expect(items(page)).toHaveCount(1);

    await clear(page).click();

    await expect(items(page)).toHaveCount(10);
    await expect(resource(page)).toHaveValue('');
    await expect(to(page)).toHaveValue('');
    await expect(clear(page)).toBeFocused();
  });

  test('says that nothing was recorded yet when there is no filter to blame', async ({ page }) => {
    await openAudit(page, { state: { events: [] } });

    await expect(page.getByRole('main')).toContainText('Nenhum evento registrado ainda');
    await expect(page.getByRole('button', { name: 'Ver todos os eventos' })).toHaveCount(0);
  });

  // ------------------------------------------------------------------------ o histórico de um item

  test('shows the history of one item, says which one, and goes back to all of them', async ({
    page,
  }) => {
    const trail = await openAudit(page);
    await items(page).nth(0).getByRole('link', { name: 'Histórico deste projeto' }).click();

    await expect(page).toHaveURL(auditOf(AURORA, { type: 'project', item: PORTAL_ID }));
    await expect(items(page)).toHaveCount(2);
    expect(await sentences(page)).toEqual(['Você editou um projeto', 'Você criou um projeto']);
    await expect(itemNote(page)).toContainText('Histórico deste projeto');
    await expect(itemNote(page)).toContainText(
      'Projeto (final 0001). São a criação, as edições e o arquivamento. Os participantes e as tarefas têm eventos próprios.',
    );
    // O caminho para o histórico que está na tela não é oferecido de novo.
    await expect(items(page).nth(0).getByRole('link')).toHaveText([/^Abrir projeto/]);
    await expectAccessible(page);

    await page.getByRole('button', { name: 'Ver todos os itens' }).click();

    // O tipo fica: o que resta são todos os projetos.
    await expect(items(page)).toHaveCount(3);
    await expect(itemNote(page)).toBeHidden();
    await expect(resource(page)).toBeFocused();
    expect(new URL(page.url()).searchParams.has('item')).toBe(false);
    expect(trail.queries().map(({ resourceId = null }) => resourceId)).toEqual([
      null,
      PORTAL_ID,
      null,
    ]);
  });

  test('names the person whose history is on screen, whoever acted', async ({ page }) => {
    await openAudit(page, { extra: { type: 'membership', item: CARLA.identityId } });

    await expect(itemNote(page)).toContainText('Histórico deste membro');
    await expect(itemNote(page)).toContainText(
      'Membro: Carla Mendes. São as mudanças de papel e a saída da organização. O que esta pessoa fez não aparece aqui.',
    );
  });

  test('keeps the item while its type is the one chosen, and drops it with another', async ({
    page,
  }) => {
    const trail = await openAudit(page, { extra: { type: 'project', item: PORTAL_ID } });

    await action(page).selectOption({ label: 'Projeto criado' });
    await apply(page);
    await expect(items(page)).toHaveCount(1);
    await expect(itemNote(page)).toBeVisible();

    await resource(page).selectOption({ label: 'Tarefas' });
    await apply(page);
    await expect(itemNote(page)).toBeHidden();
    // A nota sai antes de a resposta chegar, então é a própria frase que precisa ser esperada.
    await expect(page.locator('.nx-activity__text')).toHaveText(['Davi Rocha concluiu uma tarefa']);
    expect(trail.queries().at(-1)).toEqual({ limit: '25', resourceType: 'task' });
  });

  // ------------------------------------------------------------------------------- página a página

  test.describe('page by page', () => {
    /**
     * Sessenta eventos, de dois tipos, para que uma página de um filtro seja diferente de uma de
     * tudo.
     */
    const many = () =>
      Array.from({ length: 60 }, (_, index) =>
        auditEvent(
          index,
          index % 2 === 0 ? 'project.updated' : 'task.updated',
          index % 2 === 0 ? 'project' : 'task',
          index % 2 === 0 ? PORTAL_ID : TASK_ID,
          { kind: 'IDENTITY', identityId: ANA.identityId, currentDisplayName: ANA.displayName },
        ),
      );
    const position = (page) => page.getByRole('navigation', { name: /Páginas/ });

    test('reads one page at a time, and starts over when the filters change', async ({ page }) => {
      const trail = await openAudit(page, { state: { events: many() } });
      await expect(items(page)).toHaveCount(25);

      await position(page).getByRole('button', { name: 'Próxima' }).click();
      await expect(position(page)).toContainText('Página 2');
      await expect(items(page)).toHaveCount(25);
      expect(trail.queries().at(-1)).toHaveProperty('cursor');

      await resource(page).selectOption({ label: 'Tarefas' });
      await apply(page);

      // Um cursor pertence aos filtros para os quais foi emitido: nenhum viaja com os novos.
      await expect(position(page)).toContainText('Página 1');
      await expect(items(page).first()).toContainText('Tarefa (final c3d4)');
      expect(trail.queries().at(-1)).toEqual({ limit: '25', resourceType: 'task' });
    });

    test('says once whose history it is, and not again at every page', async ({ page }) => {
      await openAudit(page, {
        state: { events: many() },
        extra: { type: 'project', item: PORTAL_ID },
      });
      await expect(items(page)).toHaveCount(25);
      // A nota está na região viva da página: escrevê-la de novo é anunciá-la de novo.
      await itemNote(page).evaluate((note) => {
        note.dataset.writes = '0';
        new MutationObserver((records) => {
          note.dataset.writes = String(Number(note.dataset.writes) + records.length);
        }).observe(note, { childList: true, characterData: true, subtree: true });
      });

      await position(page).getByRole('button', { name: 'Próxima' }).click();

      await expect(position(page)).toContainText('Página 2');
      await expect(items(page)).toHaveCount(5);
      await expect(itemNote(page)).toContainText('Histórico deste projeto');
      await expect(itemNote(page)).toHaveAttribute('data-writes', '0');
    });

    test('never draws the late answer of the filters that were left', async ({ page }) => {
      const trail = await openAudit(page);
      const held = trail.hold('audit');
      const abandoned = page.waitForEvent('requestfailed', (request) =>
        request.url().includes('resourceType=invitation'),
      );
      await resource(page).selectOption({ label: 'Convites' });
      await apply(page);

      await resource(page).selectOption({ label: 'Tarefas' });
      await apply(page);

      // A leitura deixada para trás é abandonada, e não só ignorada: não há resposta a desenhar.
      await abandoned;
      held.release();
      await expect(items(page)).toHaveCount(1);
      expect(await sentences(page)).toEqual(['Davi Rocha concluiu uma tarefa']);
    });
  });

  // ------------------------------------------------------------------- o que não pode ser mostrado

  test('says that it does not know what the backend started to record, and shows no code', async ({
    page,
  }) => {
    await openAudit(page, {
      state: {
        events: [
          auditEvent(1, 'payment.confirmed', 'payment', PORTAL_ID, {
            kind: 'IDENTITY',
            identityId: ANA.identityId,
            currentDisplayName: ANA.displayName,
          }),
        ],
      },
    });

    expect(await sentences(page)).toEqual([
      'Ana Souza fez uma ação que esta tela ainda não sabe descrever',
    ]);
    await expect(items(page)).toContainText('Tipo de item que esta tela ainda não conhece');
    await expect(items(page).getByRole('link')).toHaveCount(0);
    await expect(page.getByRole('main')).not.toContainText(/payment|confirmed/);
  });

  test('writes every name as text', async ({ page }) => {
    const name = '<img src=x onerror=document.title="x">';
    await openAudit(page, {
      state: {
        events: [
          auditEvent(1, 'membership.role_changed', 'membership', CARLA.identityId, {
            kind: 'IDENTITY',
            identityId: ANA.identityId,
            currentDisplayName: name,
          }),
        ],
        people: [{ ...CARLA, displayName: name }],
      },
    });

    await expect(items(page).locator('strong')).toHaveText(name);
    await expect(items(page)).toContainText(`Membro: ${name}`);
    await expect(page.locator('main img')).toHaveCount(0);
    await expect(page).toHaveTitle(`Auditoria · ${AURORA.name} · Nexus`);
  });

  test('shows the events without the names when the names cannot be read, and says so', async ({
    page,
  }) => {
    await signedInWith(page);
    const trail = await simulateAudit(page, AURORA);
    trail.refuseNext('collaborators', problem(503, 'platform.dependency_unavailable'));

    await page.goto(auditOf(AURORA));

    await expect(items(page)).toHaveCount(10);
    await expect(items(page).nth(3)).toContainText('Membro: Pessoa (final 6a71)');
    await expect(page.getByRole('main')).toContainText(/nomes/i);
    await expect(page.locator('.nx-people__note')).toBeVisible();
    await expect(page.getByRole('alert')).toHaveCount(0);

    // A próxima leitura pede os nomes de novo, e a nota sai junto com o motivo dela.
    await apply(page);
    await expect(items(page).nth(3)).toContainText('Membro: Carla Mendes');
    await expect(page.locator('.nx-people__note')).toBeHidden();
  });

  test('a trail that could not be read says so, keeps the filters, and is read again', async ({
    page,
  }) => {
    const reference = 'c0ffee00-0000-4000-8000-000000000010';
    await signedInWith(page);
    const trail = await simulateAudit(page, AURORA);
    trail.refuseNext('audit', problem(503, 'platform.dependency_unavailable', reference));

    await page.goto(auditOf(AURORA, { type: 'task' }));

    const alert = page.getByRole('main').getByRole('alert');
    await expect(alert).toContainText('Serviço temporariamente indisponível');
    await expect(alert).toContainText(reference);
    await expect(resource(page)).toHaveValue('task');

    await page.getByRole('button', { name: 'Tentar novamente' }).click();
    await expect(items(page)).toHaveCount(1);
    await expect(page.getByRole('main').getByRole('alert')).toHaveCount(0);
  });

  test('says that the role does not allow it when the backend refuses what the page offered', async ({
    page,
  }) => {
    await signedInWith(page);
    const trail = await simulateAudit(page, AURORA);
    trail.refuseNext('audit', problem(403, 'authorization.permission_denied'));

    await page.goto(auditOf(AURORA));

    await expect(page.getByRole('main').getByRole('alert')).toContainText(
      'Seu papel na organização não permite esta ação.',
    );
    await expect(items(page)).toHaveCount(0);
    // Perguntar de novo seria ser recusado de novo.
    await expect(page.getByRole('button', { name: 'Tentar novamente' })).toHaveCount(0);
  });

  test('a suspension found by the reading replaces the whole page', async ({ page }) => {
    await signedInWith(page);
    const trail = await simulateAudit(page, AURORA);
    trail.refuseNext('audit', problem(403, 'tenant.suspended'));

    await page.goto(auditOf(AURORA));

    await expect(heading(page)).toHaveText(`${AURORA.name} está suspensa`);
    await expect(filters(page)).toHaveCount(0);
    await expect(nav(page)).toHaveCount(0);
  });

  test('a session that ended is announced once, and no event is made up', async ({ page }) => {
    await signedInWith(page);
    const trail = await simulateAudit(page, AURORA);
    trail.refuseNext('audit', sessionExpired());

    await page.goto(auditOf(AURORA));

    await expect(page.getByRole('dialog', { name: 'Sua sessão terminou' })).toHaveCount(1);
    await expect(items(page)).toHaveCount(0);
  });

  test('explains a suspended organization and asks for nothing of it', async ({ page }) => {
    await signedInWith(page);
    const trail = await simulateAudit(page, VERTICE);

    await page.goto(auditOf(VERTICE));

    await expect(heading(page)).toHaveText(`${VERTICE.name} está suspensa`);
    expect(trail.requests).toEqual([]);
  });

  for (const [description, query] of [
    [
      'an organization that is not of the person',
      '?organization=3b1f8c2e-7d4a-4e9b-a6c5-0f1e2d3c4b5a',
    ],
    ['no organization', '?type=project'],
    ['a value that is no identifier', '?organization=estudio-aurora'],
  ]) {
    test(`shows nothing for an address with ${description}`, async ({ page }) => {
      const asked = [];
      page.on('request', (request) => {
        if (/\/organizations\/[^/]+\//.test(new URL(request.url()).pathname)) {
          asked.push(request.url());
        }
      });
      await signedInWith(page);

      await page.goto(`/audit${query}`);

      await expect(heading(page)).toHaveText('Não encontramos esta organização');
      expect(asked).toEqual([]);
    });
  }

  test('sends a visitor without a session to the entry page', async ({ page }) => {
    await answerSession(page, signedOut());

    await page.goto(auditOf(AURORA));

    await expect(page).toHaveURL(/\/$/);
  });

  test('is reached from the latest events of the overview', async ({ page }) => {
    await signedInWith(page);
    await simulateOverview(page, AURORA);
    await page.goto(`/overview?organization=${AURORA.id}`);
    const link = page.getByRole('link', { name: 'Ver o histórico completo' });
    await expect(link).toBeVisible();
    // Respostas para a página que está prestes a abrir: a simulação registrada por último é
    // perguntada primeiro.
    await simulateAudit(page, AURORA);

    await link.click();

    await expect(page).toHaveURL(auditOf(AURORA));
    await expect(items(page)).toHaveCount(10);
  });

  test('has no accessibility violation', async ({ page }) => {
    await openAudit(page);

    await expectAccessible(page);
  });
});
