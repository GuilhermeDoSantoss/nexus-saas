/**
 * As requisições de pagamento e o que uma resposta precisa ter para ser desenhada. O corpo enviado
 * é conferido por inteiro: é o último ponto em que um dado de cartão em claro seria visto.
 */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { createOrganizationScope } from '../../src/shared/api/organization-scope.js';
import {
  createPayment,
  isPayment,
  isPaymentPage,
  listPayments,
  openCardAuthentication,
  readPayment,
  readPaymentOptions,
} from '../../src/shared/api/payments-api.js';

const AURORA = '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10';
const PAYMENT = 'e1000000-0000-4000-8000-000000000001';
const PAYMENTS = `/app/api/v1/organizations/${AURORA}/payments`;

const PIX = {
  id: PAYMENT,
  plan: 'PRO',
  method: 'PIX',
  status: 'AWAITING_PAYMENT',
  amountCents: 4990,
  currency: 'BRL',
  periodDays: 30,
  createdAt: '2027-01-12T14:03:00Z',
  expiresAt: '2027-01-12T14:33:00Z',
  confirmedAt: null,
  pixCode: 'PIX SIMULADO',
};

let scope;

/** Responde a próxima requisição com este corpo. */
function answer(body) {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValue(
        new Response(JSON.stringify(body), { headers: { 'Content-Type': 'application/json' } }),
      ),
  );
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-of-the-test';
  scope = createOrganizationScope(AURORA);
});

describe('createPayment', () => {
  it('sends the purchase with its key, and no card when the method asks for none', async () => {
    answer(PIX);

    await expect(
      createPayment(
        scope,
        { method: 'PIX', payerDocument: '12345678909' },
        { idempotencyKey: 'k'.repeat(32) },
      ),
    ).resolves.toEqual(PIX);

    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(PAYMENTS);
    expect(options.method).toBe('POST');
    expect(options.headers['Idempotency-Key']).toBe('k'.repeat(32));
    expect(JSON.parse(options.body)).toEqual({
      plan: 'PRO',
      method: 'PIX',
      payerDocument: '12345678909',
    });
  });

  it('sends of a card only what was encrypted and the name printed on it', async () => {
    answer({ ...PIX, method: 'CREDIT_CARD' });

    await createPayment(
      scope,
      {
        method: 'CREDIT_CARD',
        payerDocument: '12345678909',
        card: {
          encrypted: 'AAAA',
          holderName: 'Ana Prado',
          number: '4242424242424242',
          securityCode: '123',
        },
      },
      { idempotencyKey: 'k'.repeat(32) },
    );

    const { body } = fetch.mock.calls[0][1];
    expect(JSON.parse(body)).toEqual({
      plan: 'PRO',
      method: 'CREDIT_CARD',
      payerDocument: '12345678909',
      card: { encrypted: 'AAAA', holderName: 'Ana Prado' },
    });
    expect(body).not.toContain('4242');
  });

  it('sends with a debit card the confirmation of the bank, and no data of who pays', async () => {
    answer({ ...PIX, method: 'DEBIT_CARD' });
    const authenticationId = '3DS_0000000F-0000-4000-8000-00000000001F';

    await createPayment(
      scope,
      {
        method: 'DEBIT_CARD',
        payerDocument: '12345678909',
        card: {
          encrypted: 'AAAA',
          holderName: 'Ana Prado',
          authenticationId,
          cardholder: { email: 'ana@exemplo.com' },
        },
      },
      { idempotencyKey: 'k'.repeat(32) },
    );

    expect(JSON.parse(fetch.mock.calls[0][1].body).card).toEqual({
      encrypted: 'AAAA',
      holderName: 'Ana Prado',
      authenticationId,
    });
  });
});

describe('openCardAuthentication', () => {
  const SESSION = { session: 'SESSAO', expiresAt: '2027-01-12T14:33:00.123Z' };

  it('asks for a session, with no body, and answers it with its deadline', async () => {
    answer({ ...SESSION, other: 'x' });

    await expect(openCardAuthentication(scope)).resolves.toEqual(SESSION);
    const [address, options] = fetch.mock.calls[0];
    expect(address).toBe(`/app/api/v1/organizations/${AURORA}/card-authentications`);
    expect(options.method).toBe('POST');
    expect(options.headers['X-XSRF-TOKEN']).toBe('token-of-the-test');
    expect(options.body).toBeUndefined();
  });

  it.each([
    null,
    {},
    { ...SESSION, session: '' },
    { ...SESSION, session: 1 },
    { ...SESSION, expiresAt: null },
    { ...SESSION, expiresAt: 'amanhã' },
  ])('refuses %j, and does not repeat it', async (body) => {
    answer(body);
    await expect(openCardAuthentication(scope)).rejects.toThrow(
      new TypeError('Unexpected card authentication'),
    );
  });
});

describe('the readings', () => {
  it('reads one payment by its identifier', async () => {
    answer(PIX);

    await expect(readPayment(scope, PAYMENT)).resolves.toEqual(PIX);
    expect(fetch.mock.calls[0][0]).toBe(`${PAYMENTS}/${PAYMENT}`);
  });

  it('asks for a bounded page of the history', async () => {
    answer({ items: [], nextCursor: null });

    await listPayments(scope, { cursor: 'abc_-9', limit: 10 });
    expect(fetch.mock.calls[0][0]).toBe(`${PAYMENTS}?limit=10&cursor=abc_-9`);
  });

  it('keeps of the options the methods the page knows how to show', async () => {
    answer({
      environment: 'SANDBOX',
      methods: [
        { method: 'PIX', cardPublicKey: null },
        { method: 'BOLETO', cardPublicKey: null },
        { method: 'CREDIT_CARD', cardPublicKey: 'MIIB' },
      ],
    });

    await expect(readPaymentOptions(scope)).resolves.toEqual({
      environment: 'SANDBOX',
      methods: [
        { method: 'PIX', cardPublicKey: null },
        { method: 'CREDIT_CARD', cardPublicKey: 'MIIB' },
      ],
    });
    expect(fetch.mock.calls[0][0]).toBe(`/app/api/v1/organizations/${AURORA}/payment-options`);
  });

  // O ambiente diz se um cartão verdadeiro pode ser digitado: na dúvida, a tela não oferece compra.
  it.each([
    {},
    { methods: [] },
    { environment: 'PRODUCTION', methods: [] },
    { environment: 'SANDBOX' },
    { environment: null, methods: [{ method: 'PIX', cardPublicKey: null }] },
    { environment: 'SANDBOX', methods: [{ method: 'CREDIT_CARD', cardPublicKey: 7 }] },
    null,
  ])('refuses the options %j', async (options) => {
    answer(options);

    await expect(readPaymentOptions(scope)).rejects.toThrow(TypeError);
  });
});

describe('isPayment', () => {
  it('accepts what the contract promises', () => {
    expect(isPayment(PIX)).toBe(true);
    expect(isPayment({ ...PIX, status: 'CONFIRMED', expiresAt: null, pixCode: null })).toBe(true);
  });

  it.each([
    null,
    undefined,
    {},
    { ...PIX, id: 'one' },
    { ...PIX, status: 'PAID' },
    { ...PIX, method: 'BOLETO' },
    { ...PIX, amountCents: 49.9 },
    { ...PIX, currency: 'USD' },
    { ...PIX, createdAt: 'ontem' },
    { ...PIX, expiresAt: 'amanhã' },
    { ...PIX, pixCode: 7 },
  ])('refuses %j', (candidate) => {
    expect(isPayment(candidate)).toBe(false);
  });
});

describe('isPaymentPage', () => {
  const { pixCode, ...entry } = PIX;
  const item = { ...entry, divergences: [], reversals: [] };

  it('accepts a page of the history, whose entries have no code', () => {
    expect(pixCode).toBeTruthy();
    expect(isPaymentPage({ items: [item], nextCursor: null })).toBe(true);
    expect(isPaymentPage({ items: [], nextCursor: 'abc' })).toBe(true);
  });

  it.each([
    null,
    {},
    { items: [{}], nextCursor: null },
    { items: [entry], nextCursor: null },
    { items: [{ ...item, divergences: null }], nextCursor: null },
    { items: [{ ...item, reversals: null }], nextCursor: null },
  ])('refuses %j', (page) => {
    expect(isPaymentPage(page)).toBe(false);
  });
});
