/** O histórico de pagamentos: o que se lê de cada um, e o caminho para o que está em aberto. */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createPaymentHistory, paymentEntry } from '../../src/features/plan/payment-history.js';

const ORGANIZATION = { id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10', name: 'Aurora', role: 'OWNER' };
const entry = (overrides = {}) => ({
  id: 'e1000000-0000-4000-8000-000000000001',
  plan: 'PRO',
  method: 'CREDIT_CARD',
  status: 'CONFIRMED',
  amountCents: 4990,
  currency: 'BRL',
  periodDays: 30,
  createdAt: '2027-01-12T14:03:00Z',
  expiresAt: null,
  confirmedAt: '2027-01-12T14:04:00Z',
  divergences: [],
  reversals: [],
  ...overrides,
});
const plain = (node) => node.textContent.replaceAll('\u00a0', ' ');

afterEach(() => document.body.replaceChildren());

describe('paymentEntry', () => {
  it('tells what was charged, how, when and how it ended', () => {
    const item = paymentEntry(entry(), ORGANIZATION.id);
    expect(plain(item)).toContain('PRO por 30 dias, R$ 49,90');
    expect(plain(item)).toContain('Cartão de crédito');
    expect(plain(item)).toContain('Confirmado em');
    expect(item.querySelector('.nx-badge--success').textContent).toBe('Pago');
    expect(item.querySelector('a')).toBeNull();
  });

  it.each(['CREATED', 'AWAITING_PAYMENT', 'PROCESSING'])(
    'leads from a charge that is %s to the page that follows it',
    (status) => {
      const item = paymentEntry(entry({ status, confirmedAt: null }), ORGANIZATION.id);
      expect(item.querySelector('a').getAttribute('href')).toBe(
        `/checkout?organization=${ORGANIZATION.id}`,
      );
      expect(plain(item)).not.toContain('Confirmado em');
    },
  );

  it('writes each movement of money that the status does not tell', () => {
    const item = paymentEntry(
      entry({ reversals: [{ kind: 'REFUND', recordedAt: '2027-01-15T14:00:00Z' }] }),
      ORGANIZATION.id,
    );
    expect(item.querySelector('.badge').textContent).toBe('Devolvido');
    expect(item.querySelectorAll('.nx-payment-list__note')).toHaveLength(1);
  });
});

describe('createPaymentHistory', () => {
  let request;
  const page = { leavesPage: () => false };

  beforeEach(() => {
    request = vi.fn();
  });

  /** Abre o histórico na página. */
  async function open() {
    const history = createPaymentHistory({ organization: ORGANIZATION, scope: { request }, page });
    document.body.append(history.element);
    await history.open();
  }

  it('asks for ten at a time, the most recent first', async () => {
    request.mockResolvedValue({ items: [entry()], nextCursor: null });
    await open();
    expect(request).toHaveBeenCalledOnce();
    expect(request.mock.calls[0][0]).toBe('/payments?limit=10');
    expect(document.querySelectorAll('li.nx-payment-list__item')).toHaveLength(1);
  });

  it('says there is none when there is none', async () => {
    request.mockResolvedValue({ items: [], nextCursor: null });
    await open();
    expect(document.body.textContent).toContain('Nenhum pagamento até agora');
  });

  // O segundo poderia ser desenhado, e sairia com "R$" em um valor que não é em reais.
  it.each([
    ['something else', { id: 'x' }],
    ['an amount in another currency', entry({ currency: 'USD' })],
  ])('draws the error, and not an empty history, when it brings %s', async (_, item) => {
    request.mockResolvedValue({ items: [item], nextCursor: null });
    await open();
    expect(document.querySelector('li.nx-payment-list__item')).toBeNull();
    expect(document.body.textContent).not.toContain('Nenhum pagamento até agora');
    expect(document.querySelector('[role="alert"]')).not.toBeNull();
  });
});
