/**
 * The usage card of the projects page and of the overview: what it says for each situation of the
 * plan and each role, and that a failure to read it never becomes numbers on screen.
 *
 * The wording per situation is a business rule: at the limit the card names what frees a slot,
 * only a proprietário is told about contracting, and nobody is told that contracting can already
 * be done.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import { ApiError } from '../../src/shared/api/problem.js';
import { createPlanUsage, usageGuidance } from '../../src/shared/components/plan-usage.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};

const usage = (overrides = {}) => ({
  plan: 'FREE',
  activeProjectLimit: 5,
  activeProjects: 2,
  slotsLeft: 3,
  overLimit: false,
  asOf: '2027-01-20T12:00:00Z',
  ...overrides,
});

const AT_LIMIT = usage({ activeProjects: 5, slotsLeft: 0 });
const OVER_LIMIT = usage({ activeProjects: 12, slotsLeft: 0, overLimit: true });

describe('usageGuidance', () => {
  it.each(ROLE_CODES)('tells %s how many slots are left, in a neutral tone', (role) => {
    expect(usageGuidance(usage(), role)).toEqual({
      tone: 'neutral',
      lines: ['Restam 3 vagas para novos projetos. Projetos arquivados não contam no limite.'],
    });
  });

  it('writes one slot in the singular', () => {
    expect(usageGuidance(usage({ activeProjects: 4, slotsLeft: 1 }), 'MEMBER').lines).toEqual([
      'Resta 1 vaga para um novo projeto. Projetos arquivados não contam no limite.',
    ]);
  });

  it('at the limit, tells who manages projects to archive one', () => {
    for (const role of ['OWNER', 'ADMIN', 'MANAGER']) {
      const { tone, lines } = usageGuidance(AT_LIMIT, role);

      expect(tone).toBe('warning');
      expect(lines[0]).toBe(
        'O limite de projetos ativos do plano foi atingido. Para criar outro, arquive um projeto que não esteja mais em uso: o arquivamento libera a vaga.',
      );
    }
  });

  it('at the limit, tells who cannot archive only what frees the slot', () => {
    for (const role of ['MEMBER', 'VIEWER']) {
      expect(usageGuidance(AT_LIMIT, role).lines[0]).toBe(
        'O limite de projetos ativos do plano foi atingido. Arquivar um projeto libera a vaga para um novo.',
      );
    }
  });

  it('tells only a proprietário about contracting, and that it is not available yet', () => {
    expect(usageGuidance(AT_LIMIT, 'OWNER').lines[1]).toBe(
      'O plano PRO permite até 50 projetos ativos. A contratação pelo Nexus ainda não está disponível.',
    );
  });

  it.each(['ADMIN', 'MANAGER', 'MEMBER', 'VIEWER'])(
    'says nothing to %s about contracting or about another plan',
    (role) => {
      for (const situation of [AT_LIMIT, OVER_LIMIT]) {
        expect(usageGuidance(situation, role).lines.join(' ')).not.toMatch(/\bPRO\b|[Cc]ontrat/);
      }
    },
  );

  it('offers no other plan to an organization that is already on PRO', () => {
    const full = usage({ plan: 'PRO', activeProjectLimit: 50, activeProjects: 50, slotsLeft: 0 });

    for (const role of ROLE_CODES) {
      const { tone, lines } = usageGuidance(full, role);

      expect(tone).toBe('warning');
      expect(lines).toHaveLength(1);
      expect(lines[0]).not.toContain('PRO');
    }
  });

  it('above the limit, says that nothing was deleted and when creations come back', () => {
    const { tone, lines } = usageGuidance(OVER_LIMIT, 'OWNER');

    expect(tone).toBe('warning');
    expect(lines).toEqual([
      'Esta organização está acima do limite do plano: 12 projetos ativos para um limite de 5. Nada foi apagado, e os projetos existentes continuam funcionando.',
      'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite: arquive os que não estão mais em uso.',
      'O plano PRO permite até 50 projetos ativos. A contratação pelo Nexus ainda não está disponível.',
    ]);
  });

  it('above the limit, does not tell a role that cannot archive to archive', () => {
    const { lines } = usageGuidance(OVER_LIMIT, 'VIEWER');

    expect(lines[1]).toBe(
      'Novos projetos voltam a ser criados quando o número de ativos ficar abaixo do limite.',
    );
    expect(lines.join(' ')).not.toContain('arquive');
  });

  it('writes one active project in the singular', () => {
    const one = usage({ activeProjectLimit: 0, activeProjects: 1, slotsLeft: 0, overLimit: true });

    expect(usageGuidance(one, 'OWNER').lines[0]).toContain('1 projeto ativo para um limite de 0');
  });

  it.each(ROLE_CODES)('never tells %s that a plan can be contracted now', (role) => {
    for (const situation of [usage(), AT_LIMIT, OVER_LIMIT]) {
      const text = usageGuidance(situation, role).lines.join(' ');

      expect(text).not.toMatch(/contrate|assine|clique|comprar/i);
    }
  });
});

describe('createPlanUsage', () => {
  const json = (body, init = {}) =>
    new Response(JSON.stringify(body), {
      ...init,
      headers: { 'Content-Type': 'application/json', ...init.headers },
    });

  const problem = (status, code) =>
    json({ status, code }, { status, headers: { 'Content-Type': 'application/problem+json' } });

  /** Lets the reads in flight settle: a card reads without anybody awaiting it. */
  const settled = () =>
    vi.waitFor(() => expect(card.element.querySelector('[role="status"]')).toBeNull());

  let card;
  let page;

  function open(organization = AURORA) {
    card = createPlanUsage({
      organization,
      scope: createOrganizationScope(organization.id),
      page,
    });
    document.body.append(card.element);
    card.open();
  }

  beforeEach(() => {
    vi.stubGlobal('fetch', vi.fn());
    page = { leavesPage: vi.fn(() => false) };
  });

  afterEach(() => {
    document.body.replaceChildren();
  });

  it('is a section named by its title, loading until the numbers arrive', async () => {
    let answer;
    fetch.mockReturnValue(new Promise((resolve) => (answer = resolve)));

    open();

    const title = document.getElementById(card.element.getAttribute('aria-labelledby'));
    expect(card.element.tagName).toBe('SECTION');
    expect(title.textContent).toBe('Uso do plano');
    expect(card.element.querySelector('[role="status"]').textContent).toBe(
      'Carregando o uso do plano',
    );

    answer(json(usage()));
    await settled();
    expect(card.element.querySelector('.nx-usage__figure').textContent).toBe(
      '2 de 5 projetos ativos',
    );
  });

  it('writes the numbers of the backend, the plan and a meter that says the same', async () => {
    fetch.mockResolvedValue(json(usage()));

    open();
    await settled();

    expect(card.element.querySelector('.badge').textContent).toBe('Plano FREE');
    const meter = card.element.querySelector('meter');
    expect(meter.getAttribute('max')).toBe('5');
    expect(meter.getAttribute('value')).toBe('2');
    expect(meter.getAttribute('aria-valuetext')).toBe('2 de 5 projetos ativos');
    expect(meter.classList.contains('nx-usage__meter--full')).toBe(false);
    expect(card.element.querySelector('.nx-usage__note').textContent).toContain('Restam 3 vagas');
  });

  it('leads every role to the page of the plan', async () => {
    fetch.mockImplementation(async () => json(usage()));

    for (const role of ROLE_CODES) {
      open({ ...AURORA, role });
      await settled();

      const link = card.element.querySelector('a');
      expect(link.textContent).toBe('Ver plano e consumo');
      expect(link.getAttribute('href')).toBe(`/plan?organization=${AURORA.id}`);
    }
  });

  it('marks the meter as full at the limit and writes the guidance as a warning', async () => {
    fetch.mockResolvedValue(json(AT_LIMIT));

    open();
    await settled();

    expect(card.element.querySelector('meter').classList).toContain('nx-usage__meter--full');
    expect(card.element.querySelector('.nx-usage__note--warning')).not.toBeNull();
  });

  it('keeps the meter within its scale above the limit: the numbers say by how much', async () => {
    fetch.mockResolvedValue(json(OVER_LIMIT));

    open();
    await settled();

    const meter = card.element.querySelector('meter');
    expect(meter.getAttribute('value')).toBe('5');
    expect(meter.getAttribute('aria-valuetext')).toBe('12 de 5 projetos ativos');
    expect(card.element.querySelector('.nx-usage__figure').textContent).toBe(
      '12 de 5 projetos ativos',
    );
  });

  it('words the guidance for the role of the person in the organization', async () => {
    fetch.mockResolvedValue(json(AT_LIMIT));

    open({ ...AURORA, role: 'MEMBER' });
    await settled();

    expect(card.element.textContent).toContain('Arquivar um projeto libera a vaga para um novo.');
    expect(card.element.textContent).not.toMatch(/\bPRO\b|[Cc]ontrat/);
  });

  it.each([
    ['no numbers', { plan: 'FREE' }],
    ['a plan the interface does not know', usage({ plan: 'ENTERPRISE' })],
    ['a number that is none', usage({ activeProjects: '2' })],
    ['nothing about the limit having been passed', usage({ overLimit: undefined })],
    ['nothing', null],
  ])('shows a failure, never numbers, for an answer with %s', async (_, body) => {
    fetch.mockResolvedValue(json(body));

    open();
    await settled();

    expect(card.element.querySelector('meter')).toBeNull();
    expect(card.element.textContent).not.toContain('undefined');
    expect(card.element.querySelector('h3')).not.toBeNull();
  });

  it('shows a failed read in the card, with a way to try again that reads again', async () => {
    fetch
      .mockResolvedValueOnce(problem(503, 'platform.dependency_unavailable'))
      .mockResolvedValueOnce(json(usage()));

    open();
    await settled();
    expect(card.element.querySelector('meter')).toBeNull();
    const retry = [...card.element.querySelectorAll('button')].find(
      (button) => button.textContent.trim() === 'Tentar novamente',
    );

    retry.click();
    await vi.waitFor(() => expect(card.element.querySelector('meter')).not.toBeNull());

    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('hands the refusal that is news about the whole page to the page, and draws nothing', async () => {
    fetch.mockResolvedValue(problem(403, 'tenant.suspended'));
    page.leavesPage.mockReturnValue(true);

    open();
    await vi.waitFor(() => expect(page.leavesPage).toHaveBeenCalledTimes(1));

    expect(page.leavesPage.mock.calls[0][0]).toBeInstanceOf(ApiError);
    expect(card.element.querySelector('meter')).toBeNull();
    expect(card.element.querySelector('h3')).toBeNull();
  });

  it('says plainly that it could not read when the session ended, and how to read again', async () => {
    const lost = new ApiError({ status: 401, code: 'authentication.required' });
    lost.sessionLossAnnounced = true;
    // The request layer is what marks a loss as announced, so the scope is replaced by one that
    // rejects with the error already marked.
    const scope = { request: vi.fn().mockRejectedValue(lost) };
    card = createPlanUsage({ organization: AURORA, scope, page });
    document.body.append(card.element);

    card.open();
    await settled();

    expect(card.element.querySelector('p').textContent).toBe(
      'O uso do plano não pôde ser lido agora.',
    );
    expect(card.element.querySelector('h2').textContent).toBe('Uso do plano');
    // The page announces that the session ended: the card does not say it again as an error.
    expect(card.element.querySelector('.nx-error-state')).toBeNull();
    expect(card.element.querySelector('button').textContent).toBe('Tentar novamente');
  });

  it('reads again on refresh and shows the new numbers', async () => {
    fetch
      .mockResolvedValueOnce(json(usage()))
      .mockResolvedValueOnce(json(usage({ activeProjects: 3, slotsLeft: 2 })));

    open();
    await settled();
    card.refresh();
    await vi.waitFor(() =>
      expect(card.element.querySelector('.nx-usage__figure').textContent).toBe(
        '3 de 5 projetos ativos',
      ),
    );

    expect(fetch).toHaveBeenCalledTimes(2);
  });

  it('draws only the newest read when a refresh overtakes one in flight', async () => {
    let first;
    fetch
      .mockReturnValueOnce(new Promise((resolve) => (first = resolve)))
      .mockResolvedValueOnce(json(usage({ activeProjects: 4, slotsLeft: 1 })));

    open();
    card.refresh();
    await vi.waitFor(() => expect(card.element.querySelector('meter')).not.toBeNull());
    first(json(usage({ activeProjects: 0, slotsLeft: 5 })));
    await Promise.resolve();

    expect(card.element.querySelector('.nx-usage__figure').textContent).toBe(
      '4 de 5 projetos ativos',
    );
  });

  it('draws nothing of a read that was cancelled', async () => {
    let answer;
    fetch.mockReturnValue(new Promise((resolve) => (answer = resolve)));

    open();
    card.cancel();
    answer(json(usage()));
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(card.element.querySelector('meter')).toBeNull();
    expect(page.leavesPage).not.toHaveBeenCalled();
  });
});
