/**
 * The numbers of the overview: which ones each role is shown, what each says it covers, and that
 * an incomplete answer never becomes a number on screen.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  createWorkSummary,
  isSummary,
  summaryTiles,
} from '../../src/features/dashboard/work-summary.js';

const ID = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const as = (role) => ({ id: ID, name: 'Estúdio Aurora', slug: 'aurora', status: 'ACTIVE', role });

const summary = ({ projects, tasks, ...rest } = {}) => ({
  scope: 'ORGANIZATION',
  activeMembers: 6,
  ...rest,
  projects: { active: 3, archived: 1, ...projects },
  tasks: { todo: 7, inProgress: 4, blocked: 1, done: 12, canceled: 2, overdue: 3, ...tasks },
});

const tile = (tiles, label) => tiles.find((candidate) => candidate.label === label);

describe('isSummary', () => {
  it('accepts a complete answer, with or without the number of members', () => {
    expect(isSummary(summary())).toBe(true);
    expect(isSummary(summary({ activeMembers: null }))).toBe(true);
    expect(isSummary(summary({ scope: 'ASSIGNED' }))).toBe(true);
  });

  it.each([
    ['nothing', null],
    ['no projects', { ...summary(), projects: undefined }],
    ['no tasks', { ...summary(), tasks: undefined }],
    ['an unknown scope', summary({ scope: 'EVERYTHING' })],
    ['no number of members, which is not the same as null', summary({ activeMembers: undefined })],
    ['a number that is text', summary({ projects: { active: '3' } })],
    ['a negative number', summary({ projects: { archived: -1 } })],
    ...['todo', 'inProgress', 'blocked', 'done', 'canceled', 'overdue'].map((name) => [
      `no "${name}"`,
      summary({ tasks: { [name]: undefined } }),
    ]),
  ])('refuses an answer with %s', (_, answer) => {
    expect(isSummary(answer)).toBe(false);
  });
});

describe('summaryTiles', () => {
  it('shows the four numbers, the pending ones being the three open states together', () => {
    expect(summaryTiles(summary(), as('OWNER')).map(({ label, value }) => [label, value])).toEqual([
      ['Projetos ativos', 3],
      ['Tarefas pendentes', 12],
      ['Tarefas atrasadas', 3],
      ['Membros ativos', 6],
    ]);
  });

  it.each([
    [0, 'De que você participa'],
    [1, 'De que você participa, mais 1 arquivado'],
    [12, 'De que você participa, mais 12 arquivados'],
  ])(
    'says to who reads only their projects that these are theirs (%d archived)',
    (archived, note) => {
      const tiles = summaryTiles(
        summary({ scope: 'ASSIGNED', projects: { archived } }),
        as('MEMBER'),
      );

      expect(tile(tiles, 'Projetos ativos').note).toBe(note);
    },
  );

  it.each([
    [0, 'Nenhum arquivado'],
    [1, 'Mais 1 arquivado'],
    [1200, 'Mais 1.200 arquivados'],
  ])('writes %d archived projects in words', (archived, note) => {
    const tiles = summaryTiles(summary({ projects: { archived } }), as('ADMIN'));

    expect(tile(tiles, 'Projetos ativos').note).toBe(note);
  });

  it('calls attention to late tasks only when there are any', () => {
    expect(tile(summaryTiles(summary(), as('OWNER')), 'Tarefas atrasadas')).toMatchObject({
      attention: true,
      note: 'Pendentes com o prazo vencido',
    });
    const onTime = summaryTiles(summary({ tasks: { overdue: 0 } }), as('OWNER'));
    expect(tile(onTime, 'Tarefas atrasadas')).toMatchObject({
      attention: false,
      note: 'Nenhum prazo vencido',
    });
  });

  it('leaves the members out when the role may not know how many there are', () => {
    const tiles = summaryTiles(summary({ activeMembers: null }), as('VIEWER'));

    expect(tile(tiles, 'Membros ativos')).toBeUndefined();
    expect(tiles).toHaveLength(3);
  });

  it.each([
    ['OWNER', true],
    ['ADMIN', true],
    ['MANAGER', true],
    ['MEMBER', false],
  ])('links the members page for %s: %s', (role, linked) => {
    const members = tile(summaryTiles(summary(), as(role)), 'Membros ativos');

    expect(members.link?.href ?? null).toBe(linked ? `/members?organization=${ID}` : null);
  });
});

describe('createWorkSummary', () => {
  let region;

  function open(answer, role = 'OWNER') {
    fetch.mockResolvedValue(
      new Response(JSON.stringify(answer), { headers: { 'Content-Type': 'application/json' } }),
    );
    region = createWorkSummary({
      organization: as(role),
      scope: createOrganizationScope(ID),
      page: { leavesPage: () => false },
    });
    document.body.append(region.element);
    region.open();
    return vi.waitFor(() => expect(region.element.querySelector('[role="status"]')).toBeNull());
  }

  const progress = () => region.element.querySelector('[aria-labelledby="progress-title"]');

  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn());
  });

  afterEach(() => {
    vi.useRealTimers();
    document.body.replaceChildren();
  });

  it('asks about the day where the person is', async () => {
    vi.useFakeTimers({ toFake: ['Date'], now: new Date(2027, 0, 20, 23, 30) });

    await open(summary());

    expect(fetch.mock.calls[0][0]).toBe(`/app/api/v1/organizations/${ID}/summary?today=2027-01-20`);
  });

  it('writes the numbers as terms and their values', async () => {
    await open(summary({ tasks: { todo: 1250 } }));

    const written = [...region.element.querySelectorAll('.nx-stats__item')].map((item) => [
      item.querySelector('dt').textContent,
      item.querySelector('.nx-stats__value').textContent,
    ]);
    expect(written).toEqual([
      ['Projetos ativos', '3'],
      ['Tarefas pendentes', '1.255'],
      ['Tarefas atrasadas', '3'],
      ['Membros ativos', '6'],
    ]);
  });

  it('says how much of the work is done, without the cancelled tasks', async () => {
    await open(summary());

    expect(progress().querySelector('.nx-progress__figure').textContent).toBe(
      '12 de 24 tarefas concluídas',
    );
    expect(
      [...progress().querySelectorAll('.nx-share-list__item')].map((item) => item.textContent),
    ).toEqual(['Concluídas12', 'Bloqueadas1', 'Em andamento4', 'A fazer7']);
    expect(progress().querySelector('.nx-progress__note').textContent).toBe(
      'Tarefas dos projetos ativos da organização. 2 tarefas canceladas ficam fora desta conta.',
    );
  });

  it('writes one task and one cancelled task in the singular', async () => {
    await open(
      summary({
        scope: 'ASSIGNED',
        tasks: { todo: 0, inProgress: 0, blocked: 0, done: 1, canceled: 1, overdue: 0 },
      }),
      'MEMBER',
    );

    expect(progress().querySelector('.nx-progress__figure').textContent).toBe(
      '1 de 1 tarefa concluída',
    );
    expect(progress().querySelector('.nx-progress__note').textContent).toBe(
      'Tarefas dos projetos ativos de que você participa. 1 tarefa cancelada fica fora desta conta.',
    );
  });

  it('draws no bar when the active projects have no task', async () => {
    const none = { todo: 0, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 };
    await open(summary({ tasks: none }));

    expect(progress().querySelector('svg')).toBeNull();
    expect(progress().textContent).toContain('Nenhuma tarefa para acompanhar');
    expect(progress().querySelector('a').getAttribute('href')).toBe(`/projects?organization=${ID}`);
  });

  describe('without any work', () => {
    const empty = (overrides) => ({
      scope: 'ASSIGNED',
      projects: { active: 0, archived: 0 },
      tasks: { todo: 0, inProgress: 0, blocked: 0, done: 0, canceled: 0, overdue: 0 },
      activeMembers: 6,
      ...overrides,
    });

    it('shows the first steps to who can take them, and no number', async () => {
      await open(empty({ scope: 'ORGANIZATION', activeMembers: 1 }), 'OWNER');

      expect(region.element.querySelector('h2').textContent).toBe('Primeiros passos');
      expect(region.element.querySelector('.nx-stats')).toBeNull();
    });

    it.each(['MEMBER', 'VIEWER'])('tells %s who adds them to a project', async (role) => {
      await open(empty(), role);

      expect(region.element.querySelector('h2').textContent).toBe(
        'Você ainda não participa de nenhum projeto',
      );
      expect(region.element.querySelector('.nx-stats')).toBeNull();
    });
  });

  it('shows an incomplete answer as a failure, with nothing invented', async () => {
    await open({ ...summary(), tasks: {} });

    const card = region.element.querySelector('[aria-labelledby="numbers-title"]');
    expect(card.querySelector('.nx-error-state')).not.toBeNull();
    // The failure says what could not be read, in the region the numbers would be in.
    expect(card.querySelector('h2').textContent).toBe('Números da organização');
    expect(region.element.textContent).not.toMatch(/undefined|NaN|null/);
  });

  it.each([
    ['OWNER', 'ORGANIZATION', 'Números da organização'],
    ['MANAGER', 'ASSIGNED', 'Números dos seus projetos'],
  ])('names the card of a %s by what its numbers cover', async (role, scope, title) => {
    await open(summary({ scope }), role);
    const titleShown = () =>
      region.element.querySelector('[aria-labelledby="numbers-title"] h2').textContent;
    expect(region.element.querySelector('.nx-stats')).not.toBeNull();
    expect(titleShown()).toBe(title);

    // The same name while there is no answer to tell what is covered.
    region.element.remove();
    await open({}, role);
    expect(region.element.querySelector('.nx-stats')).toBeNull();
    expect(titleShown()).toBe(title);
  });
});
