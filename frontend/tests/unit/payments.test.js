/** Como um pagamento é contado a quem comprou: a situação e o que houve com o dinheiro. */
import { describe, expect, it } from 'vitest';
import { PAYMENT_METHOD_ICONS } from '../../src/shared/components/payment-method-icon.js';
import {
  PAYMENT_METHODS,
  PAYMENT_STATUSES,
  describePayment,
  hasMoneyToReturn,
  isOpenPayment,
} from '../../src/shared/utils/payments.js';

const DETECTED = '2027-01-12T14:40:00Z';
const TREATED = '2027-01-14T09:00:00Z';

const payment = (change = {}) => ({
  id: 'e1000000-0000-4000-8000-000000000001',
  plan: 'PRO',
  method: 'PIX',
  status: 'CONFIRMED',
  amountCents: 4990,
  currency: 'BRL',
  periodDays: 30,
  createdAt: '2027-01-12T14:03:00Z',
  expiresAt: null,
  confirmedAt: '2027-01-12T14:05:00Z',
  divergences: [],
  reversals: [],
  ...change,
});

const divergence = (reason, change = {}) => ({
  reason,
  amountCents: 4990,
  currency: 'BRL',
  detectedAt: DETECTED,
  outcome: null,
  treatedAt: null,
  ...change,
});

/** O texto das notas, com espaços comuns no lugar dos que não quebram a linha. */
const notesOf = (change) =>
  describePayment(payment(change)).notes.join(' ').replaceAll('\u00a0', ' ');

describe('the catalog', () => {
  it('names the methods and the situations of the contract, and no other', () => {
    expect(Object.keys(PAYMENT_METHODS)).toEqual(['PIX', 'DEBIT_CARD', 'CREDIT_CARD']);
    expect(Object.keys(PAYMENT_STATUSES)).toEqual([
      'CREATED',
      'AWAITING_PAYMENT',
      'PROCESSING',
      'CONFIRMED',
      'DECLINED',
      'EXPIRED',
      'CANCELED',
    ]);
  });

  it.each([
    ['CREATED', true],
    ['AWAITING_PAYMENT', true],
    ['PROCESSING', true],
    ['CONFIRMED', false],
    ['DECLINED', false],
    ['EXPIRED', false],
    ['CANCELED', false],
  ])('knows whether %s may still be paid', (status, open) => {
    expect(isOpenPayment({ status })).toBe(open);
  });
});

describe('describePayment', () => {
  it('has nothing to add to an ordinary payment', () => {
    expect(describePayment(payment())).toEqual({ label: 'Pago', tone: 'success', notes: [] });
    expect(describePayment(payment({ status: 'EXPIRED', confirmedAt: null }))).toEqual({
      label: 'Expirado',
      tone: 'neutral',
      notes: [],
    });
  });

  // Um pagamento em duplicidade foi pago e não comprou nada: "Pago" sozinho faria a pessoa contar
  // com mais 30 dias que não existem.
  it('does not present a duplicate as a purchase', () => {
    const duplicate = { divergences: [divergence('DUPLICATE_PAYMENT')] };

    expect(describePayment(payment(duplicate))).toMatchObject({
      label: 'Pago em duplicidade',
      tone: 'warning',
    });
    expect(notesOf(duplicate)).toBe(
      'O PRO já estava em vigor quando este pagamento foi confirmado, e ele não iniciou outro período. A devolução dos R$ 49,90 depende da equipe que opera o Nexus.',
    );
  });

  it('says that late money did not activate the plan', () => {
    const late = {
      status: 'EXPIRED',
      confirmedAt: null,
      divergences: [divergence('LATE_PAYMENT')],
    };

    expect(describePayment(payment(late))).toMatchObject({
      label: 'Pago fora do prazo',
      tone: 'warning',
    });
    expect(notesOf(late)).toMatch(
      /^Recebemos R\$ 49,90 em .+, depois de esta cobrança ter sido encerrada\. O valor não ativou o PRO\. A devolução dos R\$ 49,90 depende/,
    );
  });

  it('says that another amount arrived, and only denies the plan when it was not activated', () => {
    const other = { divergences: [divergence('AMOUNT_MISMATCH', { amountCents: 1000 })] };

    expect(notesOf({ ...other, status: 'AWAITING_PAYMENT', confirmedAt: null })).toMatch(
      /^Recebemos R\$ 10,00, um valor diferente do cobrado\. Ele não ativou o PRO\./,
    );
    expect(notesOf(other)).toMatch(
      /^Recebemos R\$ 10,00, um valor diferente do cobrado\. A equipe/,
    );
  });

  it('does not write as reais an amount in another currency', () => {
    const foreign = {
      status: 'EXPIRED',
      divergences: [divergence('AMOUNT_MISMATCH', { currency: 'USD' })],
    };

    expect(notesOf(foreign)).toMatch(/^Recebemos um valor em outra moeda \(USD\)\./);
    expect(notesOf(foreign)).not.toContain('R$');
  });

  it('promises no return of an amount in another currency, whatever brought it', () => {
    const late = divergence('LATE_PAYMENT', { currency: 'USD' });

    expect(notesOf({ status: 'EXPIRED', divergences: [late] })).toMatch(
      /A equipe que opera o Nexus precisa conferir e tratar esse valor\.$/,
    );
  });

  it('says that the provider charged twice for the same purchase', () => {
    expect(notesOf({ divergences: [divergence('ANOTHER_CHARGE')] })).toMatch(
      /^O provedor cobrou R\$ 49,90 mais uma vez por esta mesma contratação\./,
    );
  });

  it('says what the treatment concluded, and does not ask to wait for it any more', () => {
    const returned = notesOf({
      divergences: [
        divergence('DUPLICATE_PAYMENT', { outcome: 'MONEY_RETURNED', treatedAt: TREATED }),
      ],
    });
    expect(returned).toMatch(/A devolução foi registrada em 14 de jan\. de 2027/);
    expect(returned).not.toContain('depende da equipe');

    expect(
      notesOf({
        divergences: [
          divergence('LATE_PAYMENT', { outcome: 'NOTHING_TO_RETURN', treatedAt: TREATED }),
        ],
      }),
    ).toMatch(/A conferência de 14 de jan\. de 2027 concluiu que não havia valor a devolver\./);
  });

  it.each([
    ['REFUND', 'Devolvido', /^A devolução deste pagamento foi registrada em 14 de jan\. de 2027/],
    ['CHARGEBACK', 'Contestado', /^A contestação deste pagamento foi registrada em 14 de jan/],
  ])('says that the money of a purchase went back by %s', (kind, label, text) => {
    const reversed = { reversals: [{ kind, recordedAt: TREATED }] };

    expect(describePayment(payment(reversed))).toMatchObject({ label, tone: 'warning' });
    expect(notesOf(reversed)).toMatch(text);
  });
});

describe('hasMoneyToReturn', () => {
  it('is true only while a divergence waits for its treatment', () => {
    expect(hasMoneyToReturn(payment())).toBe(false);
    expect(hasMoneyToReturn(payment({ divergences: [divergence('LATE_PAYMENT')] }))).toBe(true);
    expect(
      hasMoneyToReturn(
        payment({
          divergences: [
            divergence('LATE_PAYMENT', { outcome: 'MONEY_RETURNED', treatedAt: TREATED }),
          ],
        }),
      ),
    ).toBe(false);
  });
});

describe('PAYMENT_METHOD_ICONS', () => {
  it('has one drawing for each method there is, and no two alike', () => {
    expect(Object.keys(PAYMENT_METHOD_ICONS).sort()).toEqual(Object.keys(PAYMENT_METHODS).sort());
    expect(new Set(Object.values(PAYMENT_METHOD_ICONS)).size).toBe(
      Object.keys(PAYMENT_METHODS).length,
    );
  });
});
