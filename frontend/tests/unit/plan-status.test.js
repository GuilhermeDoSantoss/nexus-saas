/**
 * O plano em vigor e o consumo dele: o que a página lê, que respostas ela desenha, e o que os
 * números dizem em cada situação do plano.
 *
 * A regra fácil de perder aqui é sobre duas respostas. O plano e o consumo são lidos por duas
 * requisições, e um período PRO pode terminar entre elas: uma página que desenhasse as duas
 * mostraria "PRO" ao lado do limite do FREE. Um par assim é uma leitura que falhou, e ler de novo a
 * resolve.
 */
import { CirclePlus, FolderKanban, Gauge } from 'lucide';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createCurrentPlan, usageTiles } from '../../src/features/plan/current-plan.js';
import { isPlanStatus, readPlanStatus } from '../../src/features/plan/plan-api.js';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};

const READ_AT = '2027-01-20T12:00:00Z';
const PERIOD = { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' };

const usage = (overrides = {}) => ({
  plan: 'FREE',
  activeProjectLimit: 5,
  activeProjects: 2,
  slotsLeft: 3,
  overLimit: false,
  asOf: READ_AT,
  ...overrides,
});

const FREE = { plan: 'FREE', period: null, asOf: READ_AT };
const PRO = { plan: 'PRO', period: PERIOD, asOf: READ_AT };
const PRO_USAGE = usage({
  plan: 'PRO',
  activeProjectLimit: 50,
  activeProjects: 12,
  slotsLeft: 38,
});

const json = (body, init = {}) =>
  new Response(JSON.stringify(body), {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init.headers },
  });

const problem = (status, code) =>
  json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

/** Responde as duas leituras pelo endereço delas, seja qual for a ordem em que chegam. */
function answer({ subscription, usage: consumption }) {
  fetch.mockImplementation(async (url) => {
    const body = String(url).endsWith('/subscription') ? subscription : consumption;
    return body instanceof Response ? body.clone() : json(body);
  });
}

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn());
});

afterEach(() => {
  document.body.replaceChildren();
});

describe('isPlanStatus', () => {
  it.each([
    ['FREE without a period', { subscription: FREE, usage: usage() }],
    ['PRO with the two ends of its period', { subscription: PRO, usage: PRO_USAGE }],
  ])('accepts %s', (_, status) => {
    expect(isPlanStatus(status)).toBe(true);
  });

  it.each([
    ['PRO next to the usage of FREE', { subscription: PRO, usage: usage() }],
    ['FREE next to the usage of PRO', { subscription: FREE, usage: PRO_USAGE }],
    ['FREE with a period', { subscription: { ...FREE, period: PERIOD }, usage: usage() }],
    ['FREE that says nothing about the period', { subscription: { plan: 'FREE' }, usage: usage() }],
    ['PRO without a period', { subscription: { ...PRO, period: null }, usage: PRO_USAGE }],
    [
      'PRO without the start of its period',
      { subscription: { ...PRO, period: { endsAt: PERIOD.endsAt } }, usage: PRO_USAGE },
    ],
    [
      'PRO with an end that is no instant',
      { subscription: { ...PRO, period: { ...PERIOD, endsAt: 'amanhã' } }, usage: PRO_USAGE },
    ],
    [
      'a plan the interface does not know',
      { subscription: { ...PRO, plan: 'ENTERPRISE' }, usage: { ...PRO_USAGE, plan: 'ENTERPRISE' } },
    ],
    ['a usage without its numbers', { subscription: FREE, usage: usage({ slotsLeft: undefined }) }],
    ['no subscription', { subscription: null, usage: usage() }],
    ['no usage', { subscription: FREE, usage: null }],
    ['nothing', undefined],
  ])('refuses %s', (_, status) => {
    expect(isPlanStatus(status)).toBe(false);
  });
});

describe('readPlanStatus', () => {
  it('reads the two resources of the organization, without waiting for one to ask the other', async () => {
    let release;
    fetch.mockReturnValueOnce(new Promise((resolve) => (release = resolve)));
    fetch.mockResolvedValueOnce(json(usage()));

    const reading = readPlanStatus(createOrganizationScope(AURORA.id));
    await vi.waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));

    expect(fetch.mock.calls.map(([url]) => String(url))).toEqual([
      expect.stringMatching(new RegExp(`/app/api/v1/organizations/${AURORA.id}/subscription$`)),
      expect.stringMatching(new RegExp(`/app/api/v1/organizations/${AURORA.id}/usage$`)),
    ]);
    release(json(FREE));
    await expect(reading).resolves.toEqual({ subscription: FREE, usage: usage() });
  });

  it.each([
    ['the plan', { subscription: problem(403, 'access.forbidden'), usage: usage() }],
    ['the usage', { subscription: FREE, usage: problem(403, 'access.forbidden') }],
  ])('fails with the refusal of %s, and answers no half', async (_, answers) => {
    answer(answers);

    await expect(readPlanStatus(createOrganizationScope(AURORA.id))).rejects.toMatchObject({
      status: 403,
      code: 'access.forbidden',
    });
  });

  it('hands the cancellation to both requests', async () => {
    fetch.mockReturnValue(new Promise(() => {}));
    const controller = new AbortController();

    readPlanStatus(createOrganizationScope(AURORA.id), { signal: controller.signal }).catch(
      () => {},
    );
    await vi.waitFor(() => expect(fetch).toHaveBeenCalledTimes(2));
    controller.abort();

    expect(fetch.mock.calls.map(([, { signal }]) => signal.aborted)).toEqual([true, true]);
  });
});

describe('usageTiles', () => {
  it('states the limit, what is in use and what is left, each saying what it covers', () => {
    expect(usageTiles(usage())).toEqual([
      { label: 'Limite do plano', iconNode: Gauge, value: 5, note: 'Projetos ativos' },
      {
        label: 'Em uso',
        iconNode: FolderKanban,
        value: 2,
        note: 'Na organização inteira',
        attention: false,
      },
      {
        label: 'Vagas disponíveis',
        iconNode: CirclePlus,
        value: 3,
        note: 'Para novos projetos',
        attention: false,
      },
    ]);
  });

  it('at the limit asks for attention to the slots, and not to a usage that is allowed', () => {
    const [, used, left] = usageTiles(usage({ activeProjects: 5, slotsLeft: 0 }));

    expect(used).toMatchObject({ value: 5, note: 'Na organização inteira', attention: false });
    expect(left).toMatchObject({
      value: 0,
      note: 'Nenhum projeto novo pode ser criado',
      attention: true,
    });
  });

  it('above the limit says by how much', () => {
    const [, used, left] = usageTiles(usage({ activeProjects: 12, slotsLeft: 0, overLimit: true }));

    expect(used).toMatchObject({
      value: 12,
      note: 'Na organização inteira, 7 acima do limite',
      attention: true,
    });
    expect(left.attention).toBe(true);
  });
});

describe('createCurrentPlan', () => {
  let page;
  let onRead;
  let region;

  function open(role = 'OWNER') {
    region = createCurrentPlan({
      organization: { ...AURORA, role },
      scope: createOrganizationScope(AURORA.id),
      page,
      onRead,
    });
    document.body.append(region.element);
    region.open();
  }

  /** Deixa as leituras em andamento terminarem: a região lê sem ninguém esperar por ela. */
  const settled = () =>
    vi.waitFor(() => expect(region.element.querySelector('[role="status"]')).toBeNull());

  /** Os pares de rótulo e valor do período. */
  const period = () =>
    [...region.element.querySelectorAll('.nx-detail-list > div')].map((pair) =>
      [...pair.children].map((child) => child.textContent),
    );

  beforeEach(() => {
    page = { leavesPage: vi.fn(() => false) };
    onRead = vi.fn();
  });

  it('writes FREE as a plan with no end', async () => {
    answer({ subscription: FREE, usage: usage() });

    open();
    await settled();

    expect(region.element.querySelector('.nx-plan__name').textContent).toBe('FREE');
    expect(period()).toEqual([['Validade', 'Sem prazo']]);
    expect(region.element.textContent).not.toContain('renovação');
    expect(onRead).toHaveBeenCalledExactlyOnceWith(FREE);
  });

  it('writes the two ends of a PRO period with their hour, and what happens after it', async () => {
    answer({ subscription: PRO, usage: PRO_USAGE });

    open();
    await settled();

    expect(region.element.querySelector('.nx-plan__name').textContent).toBe('PRO');
    expect(period()).toEqual([
      ['Início', formatDateTime(PERIOD.startsAt)],
      ['Fim', formatDateTime(PERIOD.endsAt)],
    ]);
    expect(
      [...region.element.querySelectorAll('time')].map((time) => time.getAttribute('datetime')),
    ).toEqual([PERIOD.startsAt, PERIOD.endsAt]);
    expect(region.element.textContent).toContain(
      'Não há renovação automática. No fim do período, a organização volta ao FREE com projetos, dados e histórico preservados.',
    );
  });

  it('puts the plan before its numbers in the document, each named by its title', async () => {
    answer({ subscription: FREE, usage: usage() });

    open();
    await settled();

    const sections = [...region.element.querySelectorAll('section')];
    expect(
      sections.map(
        (section) => document.getElementById(section.getAttribute('aria-labelledby')).textContent,
      ),
    ).toEqual(['Plano em vigor', 'Consumo']);
  });

  it('writes the situation once, and leaves the other plan to the comparison', async () => {
    answer({ subscription: FREE, usage: usage({ activeProjects: 5, slotsLeft: 0 }) });

    open();
    await settled();

    expect(
      [...region.element.querySelectorAll('.nx-usage__note--warning p')].map(
        (line) => line.textContent,
      ),
    ).toEqual([
      'O limite de projetos ativos do plano foi atingido. Para criar outro, arquive um projeto que não esteja mais em uso: o arquivamento libera a vaga.',
    ]);
  });

  it('does not tell a role that cannot archive to archive', async () => {
    answer({ subscription: FREE, usage: usage({ activeProjects: 5, slotsLeft: 0 }) });

    open('VIEWER');
    await settled();

    expect(region.element.querySelector('.nx-usage__note').textContent).not.toContain('arquive');
  });

  it('draws nothing of a pair that disagrees, and reads both again when asked', async () => {
    answer({ subscription: PRO, usage: usage() });
    open();
    await settled();

    expect(region.element.querySelector('.nx-plan__name')).toBeNull();
    expect(region.element.querySelector('meter')).toBeNull();
    expect(region.element.querySelector('[role="alert"]')).not.toBeNull();
    expect(onRead).not.toHaveBeenCalled();

    answer({ subscription: FREE, usage: usage() });
    region.element.querySelector('button').click();
    await vi.waitFor(() =>
      expect(region.element.querySelector('.nx-plan__name').textContent).toBe('FREE'),
    );

    expect(fetch).toHaveBeenCalledTimes(4);
    expect(onRead).toHaveBeenCalledExactlyOnceWith(FREE);
  });

  it('hands the refusal that is news about the whole page to the page', async () => {
    page.leavesPage.mockReturnValue(true);
    answer({ subscription: problem(404, 'tenant.not_found'), usage: usage() });

    open();
    await vi.waitFor(() => expect(page.leavesPage).toHaveBeenCalled());

    expect(page.leavesPage.mock.calls[0][0]).toMatchObject({ code: 'tenant.not_found' });
    expect(region.element.querySelector('.nx-plan__name')).toBeNull();
    expect(onRead).not.toHaveBeenCalled();
  });
});
