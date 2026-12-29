/**
 * FREE and PRO side by side, and what each role reads about contracting PRO.
 *
 * Who contracts, and when there is something to contract, are rules of the product (GOV-38). Until
 * the checkout exists, no text of this card may tell anybody that a plan can be contracted now.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { contractingText, createPlanComparison } from '../../src/features/plan/plan-comparison.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const FREE = { plan: 'FREE', period: null, asOf: '2027-01-20T12:00:00Z' };
const PRO = {
  plan: 'PRO',
  period: { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' },
  asOf: '2027-01-20T12:00:00Z',
};
const OTHER_ROLES = ROLE_CODES.filter((role) => role !== 'OWNER');

/** Creates the card for a role and puts it on the page. */
function card(role = 'OWNER') {
  const comparison = createPlanComparison({ role });
  document.body.append(comparison.element);
  return comparison;
}

/** The text of every cell, row by row. */
const rows = (element) =>
  [...element.querySelectorAll('tr')].map((row) =>
    [...row.children].map((cell) => cell.textContent.replaceAll('\u00a0', ' ')),
  );

afterEach(() => {
  document.body.replaceChildren();
});

describe('contractingText', () => {
  it.each(OTHER_ROLES)('tells %s who contracts, and that nobody can yet', (role) => {
    for (const subscription of [null, FREE, PRO]) {
      expect(contractingText(role, subscription)).toBe(
        'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização. A contratação pelo Nexus ainda não está disponível.',
      );
    }
  });

  it('tells a proprietário that contracting is theirs, and that it is not available yet', () => {
    for (const subscription of [null, FREE]) {
      expect(contractingText('OWNER', subscription)).toBe(
        'Só quem tem o papel de Proprietário contrata o PRO, e esse é o seu papel nesta organização. A contratação pelo Nexus ainda não está disponível.',
      );
    }
  });

  it('with PRO in force, tells a proprietário when a new contracting becomes possible', () => {
    expect(contractingText('OWNER', PRO)).toBe(
      `O PRO está em vigor até ${formatDateTime(PRO.period.endsAt)}. Uma nova contratação só é possível depois do fim do período.`,
    );
  });

  it.each([undefined, null, 'owner', 'SOMETHING_NEW'])(
    'treats the role %s, which it does not know, as one that does not contract',
    (role) => {
      expect(contractingText(role, FREE)).toContain('Quem contrata o PRO');
    },
  );
});

describe('createPlanComparison', () => {
  it('compares the plans without waiting for the plan in force', () => {
    const { element } = card();

    expect(rows(element)).toEqual([
      ['Condição', 'FREE', 'PRO'],
      ['Projetos ativos', 'Até 5', 'Até 50'],
      ['Preço', 'Sem custo', 'R$ 49,90'],
      ['Pagamento', 'Não há', 'Único, sem renovação automática'],
      ['Validade', 'Sem prazo', '30 dias a partir da confirmação do pagamento'],
      [
        'No fim do período',
        'Não se aplica',
        'Volta ao FREE, com projetos, dados e histórico preservados',
      ],
    ]);
    expect(element.textContent).not.toContain('Em vigor');
  });

  it('is a table a screen reader can walk: named, with a heading per row and per column', () => {
    const { element } = card();

    expect(element.querySelector('caption').textContent).toBe('O que cada plano oferece');
    expect(
      [...element.querySelectorAll('thead th')].map((cell) => cell.getAttribute('scope')),
    ).toEqual(['col', 'col', 'col']);
    for (const row of element.querySelectorAll('tbody tr')) {
      expect(row.firstElementChild.tagName).toBe('TH');
      expect(row.firstElementChild.getAttribute('scope')).toBe('row');
    }
  });

  it.each([
    ['FREE', FREE, 1],
    ['PRO', PRO, 2],
  ])('marks %s as the plan in force, in words and down its column only', (_, status, column) => {
    const { element, showCurrent } = card();

    showCurrent(status);

    const headings = [...element.querySelectorAll('thead th')].map((cell) => cell.textContent);
    expect(headings.findIndex((heading) => heading.includes('Em vigor'))).toBe(column);
    expect(headings.filter((heading) => heading.includes('Em vigor'))).toHaveLength(1);
    for (const row of element.querySelectorAll('tr')) {
      expect(
        [...row.children].map((cell) => cell.classList.contains('nx-plan-table__current')),
      ).toEqual([false, column === 1, column === 2]);
    }
  });

  it('moves the mark when a later reading finds another plan', () => {
    const { element, showCurrent } = card();

    showCurrent(PRO);
    showCurrent(FREE);

    const headings = [...element.querySelectorAll('thead th')].map((cell) => cell.textContent);
    expect(headings).toEqual(['Condição', 'FREEEm vigor', 'PRO']);
    // The whole column of PRO is unmarked, and not only its heading.
    for (const row of element.querySelectorAll('tr')) {
      expect(
        [...row.children].map((cell) => cell.classList.contains('nx-plan-table__current')),
      ).toEqual([false, true, false]);
    }
    expect(element.textContent).toContain('ainda não está disponível');
  });

  it('offers no control: the contracting does not exist yet, and nothing pretends it does', () => {
    for (const role of ROLE_CODES) {
      const { element, showCurrent } = card(role);
      showCurrent(FREE);

      expect(element.querySelector('a, button, input')).toBeNull();
      expect(element.textContent).not.toMatch(/contrate|assine|clique|comprar/i);
      expect(element.textContent).toContain('Nenhuma cobrança é feita nesta versão.');
    }
  });

  it.each(ROLE_CODES)('tells %s that the contracting is not available yet', (role) => {
    // Who is told only to ask the proprietário would send them after what does not exist.
    const { element, showCurrent } = card(role);
    for (const subscription of [FREE, PRO]) {
      showCurrent(subscription);
      expect(element.querySelector('.nx-badge--warning').textContent).toBe('Ainda não disponível');
    }
  });

  it('is not announced again when the plan in force is marked', () => {
    expect(card().element.getAttribute('aria-live')).toBe('off');
  });
});
