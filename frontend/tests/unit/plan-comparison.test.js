/**
 * FREE e PRO lado a lado, e o que cada papel lê e pode fazer sobre contratar o PRO.
 *
 * Quem contrata, e quando há o que contratar, são regras do produto (GOV-38): o caminho para a
 * contratação só pode aparecer para quem é Proprietário e sem um período em vigor.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { contractingOf, createPlanComparison } from '../../src/features/plan/plan-comparison.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';
import { ROLE_CODES } from '../../src/shared/utils/roles.js';

const FREE = { plan: 'FREE', period: null, asOf: '2027-01-20T12:00:00Z' };
const PRO = {
  plan: 'PRO',
  period: { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' },
  asOf: '2027-01-20T12:00:00Z',
};
const ORGANIZATION_ID = '7d0f2c1e-4b5a-4c3d-8e9f-0a1b2c3d4e5f';
const OTHER_ROLES = ROLE_CODES.filter((role) => role !== 'OWNER');

/** Cria o cartão para um papel e o põe na página. */
function card(role = 'OWNER') {
  const comparison = createPlanComparison({ organization: { id: ORGANIZATION_ID, role } });
  document.body.append(comparison.element);
  return comparison;
}

/** O texto de cada célula, linha por linha. */
const rows = (element) =>
  [...element.querySelectorAll('tr')].map((row) =>
    [...row.children].map((cell) => cell.textContent.replaceAll('\u00a0', ' ')),
  );

afterEach(() => {
  document.body.replaceChildren();
});

describe('contractingOf', () => {
  it.each(OTHER_ROLES)('tells %s who contracts, and offers nothing', (role) => {
    for (const subscription of [null, FREE, PRO]) {
      expect(contractingOf(role, subscription)).toEqual({
        text: 'Quem contrata o PRO é quem tem o papel de Proprietário nesta organização.',
        available: false,
      });
    }
  });

  it('offers the contracting to a proprietário without a period in force', () => {
    const { text, available } = contractingOf('OWNER', FREE);

    expect(text.replaceAll('\u00a0', ' ')).toBe(
      'Pagamento único de R$ 49,90, sem renovação automática. O período de 30 dias começa quando o pagamento é confirmado.',
    );
    expect(available).toBe(true);
  });

  it('does not offer it while the plan in force is not known', () => {
    expect(contractingOf('OWNER', null).available).toBe(false);
  });

  it('with PRO in force, says when a new contracting becomes possible, and offers none', () => {
    expect(contractingOf('OWNER', PRO)).toEqual({
      text: `O PRO está em vigor até ${formatDateTime(PRO.period.endsAt)}. Uma nova contratação só é possível depois do fim do período.`,
      available: false,
    });
  });

  it.each([undefined, null, 'owner', 'SOMETHING_NEW'])(
    'treats the role %s, which it does not know, as one that does not contract',
    (role) => {
      expect(contractingOf(role, FREE).available).toBe(false);
      expect(contractingOf(role, FREE).text).toContain('Quem contrata o PRO');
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

  it('wears the color of PRO only while there is something to contract', () => {
    const { element, showCurrent } = card();
    const offer = element.querySelector('.nx-plan-contracting');
    const inviting = () => offer.classList.contains('nx-pro-surface');

    expect(inviting()).toBe(false);
    showCurrent(FREE);
    expect(inviting()).toBe(true);
    expect(offer.querySelector('a').textContent).toBe('Contratar o PRO');
    showCurrent(PRO);
    expect(inviting()).toBe(false);
    expect(offer.querySelector('a')).toBeNull();
  });

  it('moves the mark when a later reading finds another plan', () => {
    const { element, showCurrent } = card();

    showCurrent(PRO);
    showCurrent(FREE);

    const headings = [...element.querySelectorAll('thead th')].map((cell) => cell.textContent);
    expect(headings).toEqual(['Condição', 'FREEEm vigor', 'PRO']);
    // A coluna inteira do PRO fica sem a marca, e não só o título dela.
    for (const row of element.querySelectorAll('tr')) {
      expect(
        [...row.children].map((cell) => cell.classList.contains('nx-plan-table__current')),
      ).toEqual([false, true, false]);
    }
  });

  it('leads a proprietário to the contracting of this organization, once the plan is known', () => {
    const { element, showCurrent } = card('OWNER');
    expect(element.querySelector('a, button, input')).toBeNull();

    showCurrent(FREE);

    const controls = [...element.querySelectorAll('a, button, input')];
    expect(controls.map((control) => control.textContent)).toEqual(['Contratar o PRO']);
    expect(controls[0].getAttribute('href')).toBe(`/checkout?organization=${ORGANIZATION_ID}`);
  });

  it('takes the way to the contracting away when a period is in force', () => {
    const { element, showCurrent } = card('OWNER');

    showCurrent(FREE);
    showCurrent(PRO);

    expect(element.querySelector('a, button, input')).toBeNull();
  });

  it.each(OTHER_ROLES)('offers %s no control', (role) => {
    const { element, showCurrent } = card(role);
    for (const subscription of [FREE, PRO]) {
      showCurrent(subscription);
      expect(element.querySelector('a, button, input')).toBeNull();
    }
  });

  it('says to every role that no real money is charged', () => {
    for (const role of ROLE_CODES) {
      expect(card(role).element.textContent).toContain(
        'Nenhum dinheiro real é cobrado nesta versão.',
      );
    }
  });

  it('is not announced again when the plan in force is marked', () => {
    expect(card().element.getAttribute('aria-live')).toBe('off');
  });
});
