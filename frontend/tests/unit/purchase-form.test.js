/**
 * A contratação do PRO: o que é enviado, quantas vezes, e o que a pessoa lê quando a resposta é uma
 * recusa ou não chega. O dinheiro é o que está em jogo: nenhum caminho daqui pode levar alguém a
 * pagar duas vezes, nem deixar o cartão em claro sair da página.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createPurchaseForm } from '../../src/features/checkout/purchase-form.js';
import { ApiError, networkError } from '../../src/shared/api/problem.js';

const ORGANIZATION = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Aurora Digital',
  role: 'OWNER',
};
const KNOWN = 'e1000000-0000-4000-8000-000000000001';
const CREATED = 'e1000000-0000-4000-8000-000000000002';
const CNPJ = '12.ABC.345/01DE-35';
const CARD = {
  'checkout-cardNumber': '4111 1111 1111 1111',
  'checkout-cardExpiry': '12/30',
  'checkout-cardSecurityCode': '123',
  'checkout-cardHolder': 'Ana Teste',
};
const PIX_ONLY = { environment: 'SIMULATED', methods: [{ method: 'PIX', cardPublicKey: null }] };
const WITH_CARD = {
  environment: 'SANDBOX',
  methods: [
    { method: 'PIX', cardPublicKey: null },
    { method: 'CREDIT_CARD', cardPublicKey: 'CHAVE' },
  ],
};

const payment = (overrides = {}) => ({
  id: CREATED,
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
  ...overrides,
});
/** O mesmo pagamento como o histórico o traz: sem o código do Pix. */
const entry = (overrides = {}) => {
  const facts = { ...payment(overrides), divergences: [], reversals: [] };
  delete facts.pixCode;
  return facts;
};

let request;
let onPayment;
let onStale;
let leavesPage;
let encrypt;

/** Responde a contratação e, depois dela, as leituras do histórico, uma a uma. */
function answer(purchase, ...histories) {
  request.mockImplementation(async (_resource, { method = 'GET' } = {}) => {
    const next = method === 'POST' ? purchase : histories.shift();
    if (next instanceof Error) {
      throw next;
    }
    return Array.isArray(next) ? { items: next, nextCursor: null } : next;
  });
}

const sent = () => request.mock.calls.filter(([, options]) => options?.method === 'POST');
const input = (id) => document.getElementById(id);
const button = (text) =>
  [...document.querySelectorAll('button')].find((candidate) => candidate.textContent === text);
const plain = (node) => node.textContent.replaceAll('\u00a0', ' ');

/** Põe a contratação na página. */
function open(
  options = PIX_ONLY,
  loadLibrary = async () => ({ encrypt }),
  now = '2027-01-12T14:00:00Z',
) {
  document.body.append(
    createPurchaseForm({
      organization: ORGANIZATION,
      scope: { request },
      options,
      latestPaymentId: KNOWN,
      clock: { now: () => new Date(now) },
      leavesPage,
      onPayment,
      onStale,
      loadLibrary,
    }),
  );
}

/** Preenche os campos e envia. */
function submit(fields = {}) {
  for (const [id, value] of Object.entries({ 'checkout-payerDocument': CNPJ, ...fields })) {
    input(id).value = value;
  }
  document.querySelector('form').requestSubmit();
}

const chosenMethod = () => document.querySelector('input[name="method"]:checked').value;

/** Escolhe o cartão e espera os campos dele. */
async function chooseCard() {
  const choice = document.querySelector('input[value="CREDIT_CARD"]');
  choice.click();
  await vi.waitFor(() => expect(input('checkout-cardNumber')).not.toBeNull());
}

beforeEach(() => {
  window.history.replaceState(null, '', '/checkout');
  request = vi.fn();
  onPayment = vi.fn();
  onStale = vi.fn();
  leavesPage = vi.fn().mockReturnValue(false);
  encrypt = vi.fn().mockReturnValue({ encrypted: 'CIFRADO' });
});

afterEach(() => document.body.replaceChildren());

describe('what is offered', () => {
  it('only the methods of the answer, the first one chosen, and the price in the button', () => {
    open();
    expect([...document.querySelectorAll('input[name="method"]')].map((o) => o.value)).toEqual([
      'PIX',
    ]);
    expect(document.querySelector('input[name="method"]').checked).toBe(true);
    expect(plain(document.querySelector('button[type="submit"]'))).toBe('Gerar Pix de R$ 49,90');
    expect(document.body.textContent).not.toMatch(/cartão/i);
  });

  it('opens with the method kept in the address, and only with one that is offered', async () => {
    window.history.replaceState(null, '', '/checkout?organization=1&method=CREDIT_CARD');
    open(WITH_CARD);
    expect(chosenMethod()).toBe('CREDIT_CARD');
    await vi.waitFor(() => expect(input('checkout-cardNumber')).not.toBeNull());

    document.body.replaceChildren();
    open(PIX_ONLY);
    expect(chosenMethod()).toBe('PIX');
    expect(button('Gerar Pix de R$\u00a049,90')).toBeDefined();
  });

  it('keeps in the address the method, and nothing else that was filled in', async () => {
    window.history.replaceState(null, '', '/checkout?organization=1');
    const entries = window.history.length;
    open(WITH_CARD);
    expect(window.location.search).toBe('?organization=1');

    await chooseCard();
    answer(payment({ method: 'CREDIT_CARD', status: 'PROCESSING', pixCode: null }));
    submit(CARD);
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalled());
    expect(window.location.search).toBe('?organization=1&method=CREDIT_CARD');
    // Trocar de meio não é uma página nova: um único "voltar" ainda sai da contratação.
    expect(window.history.length).toBe(entries);
  });

  it('suggests the example document only where the provider is simulated', () => {
    open(PIX_ONLY);
    expect(document.body.textContent).toContain(CNPJ);
    document.body.replaceChildren();
    open(WITH_CARD);
    expect(document.body.textContent).not.toContain(CNPJ);
  });

  it('asks for the card only when it is chosen, and takes it away with the choice', async () => {
    const loadLibrary = vi.fn().mockResolvedValue({ encrypt });
    open(WITH_CARD, loadLibrary);
    expect(loadLibrary).not.toHaveBeenCalled();

    await chooseCard();
    expect(plain(document.querySelector('button[type="submit"]'))).toBe(
      'Pagar R$ 49,90 com cartão de crédito',
    );
    input('checkout-cardNumber').value = '4111';

    document.querySelector('input[value="PIX"]').click();
    expect(input('checkout-cardNumber')).toBeNull();
    await chooseCard();
    expect(input('checkout-cardNumber').value).toBe('');
  });

  it('offers another attempt when the library does not load', async () => {
    const loadLibrary = vi
      .fn()
      .mockRejectedValueOnce(new Error('blocked'))
      .mockResolvedValue({ encrypt });
    open(WITH_CARD, loadLibrary);
    document.querySelector('input[value="CREDIT_CARD"]').click();
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('Não foi possível preparar o cartão'),
    );

    button('Tentar novamente').click();
    await vi.waitFor(() => expect(input('checkout-cardNumber')).not.toBeNull());
  });

  // Quem já voltou ao Pix não pode receber de volta os campos do cartão, nem o aviso de que ele
  // falhou.
  it.each([
    ['arrives', ({ resolve }) => resolve({ encrypt })],
    ['fails', ({ reject }) => reject(new Error('blocked'))],
  ])('shows nothing of the card when the library %s after it was given up', async (_, finish) => {
    const loading = Promise.withResolvers();
    open(WITH_CARD, () => loading.promise);
    document.querySelector('input[value="CREDIT_CARD"]').click();
    const area = document.querySelector('[role="status"]').parentElement;
    document.querySelector('input[value="PIX"]').click();

    finish(loading);
    await loading.promise.catch(() => {});
    await new Promise((resolve) => setTimeout(resolve));
    expect(area.childElementCount).toBe(0);
    expect(area.hidden).toBe(true);
  });

  it('groups the number as it is typed, and leaves alone who corrects the middle of it', async () => {
    open(WITH_CARD);
    await chooseCard();
    const number = input('checkout-cardNumber');
    number.value = '41111';
    number.dispatchEvent(new Event('input'));
    expect(number.value).toBe('4111 1');

    number.value = '411 1';
    number.setSelectionRange(2, 2);
    number.dispatchEvent(new Event('input'));
    expect(number.value).toBe('411 1');
    expect(number.selectionStart).toBe(2);
  });
});

describe('the purchase', () => {
  it('is sent once, with the document without punctuation, and its answer is followed', async () => {
    answer(payment());
    open();
    submit();
    submit();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledExactlyOnceWith(payment()));

    expect(sent()).toHaveLength(1);
    const [resource, { body, idempotencyKey }] = sent()[0];
    expect(resource).toBe('/payments');
    expect(body).toEqual({ plan: 'PRO', method: 'PIX', payerDocument: '12ABC34501DE35' });
    expect(idempotencyKey).toMatch(/^[\w-]{16,128}$/);
  });

  it.each(['', '123', '111.111.111-11'])(
    'is not sent with the document "%s"',
    async (document_) => {
      open();
      submit({ 'checkout-payerDocument': document_ });
      await vi.waitFor(() =>
        expect(input('checkout-payerDocument').getAttribute('aria-invalid')).toBe('true'),
      );
      expect(request).not.toHaveBeenCalled();
    },
  );

  it('with a card, sends only what was encrypted and the name on it', async () => {
    answer(payment({ method: 'CREDIT_CARD', status: 'CONFIRMED' }));
    open(WITH_CARD);
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledOnce());

    const [, { body }] = sent()[0];
    expect(body.card).toEqual({
      encrypted: 'CIFRADO',
      holderName: expect.stringMatching(/^ana teste$/i),
    });
    const everything = JSON.stringify(request.mock.calls);
    expect(everything).not.toContain('4111');
    expect(everything).not.toContain('123"');
    expect(encrypt).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({ number: '4111111111111111', securityCode: '123' }),
      'CHAVE',
    );
  });

  it('with a card that has a problem, encrypts and sends nothing', async () => {
    open(WITH_CARD);
    await chooseCard();
    submit({ ...CARD, 'checkout-cardNumber': '4111 1111 1111 1112' });
    await vi.waitFor(() =>
      expect(input('checkout-cardNumber').getAttribute('aria-invalid')).toBe('true'),
    );
    expect(encrypt).not.toHaveBeenCalled();
    expect(request).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(input('checkout-cardNumber'));
  });

  it('tells an expired card by the time of the server, not of the device', async () => {
    open(WITH_CARD, undefined, '2031-01-05T12:00:00Z');
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() =>
      expect(input('checkout-cardExpiry').getAttribute('aria-invalid')).toBe('true'),
    );
    expect(encrypt).not.toHaveBeenCalled();
  });

  it('shows a refusal of the library at the field it speaks of', async () => {
    encrypt.mockReturnValue({ fields: ['cardSecurityCode'] });
    open(WITH_CARD);
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() =>
      expect(input('checkout-cardSecurityCode').getAttribute('aria-invalid')).toBe('true'),
    );
    expect(request).not.toHaveBeenCalled();
  });

  it('sends nothing when the library refuses for a reason the person cannot correct', async () => {
    encrypt.mockReturnValue({ fields: [] });
    open(WITH_CARD);
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain(
        'Não foi possível proteger os dados do cartão, e nada foi enviado.',
      ),
    );
    expect(request).not.toHaveBeenCalled();
  });

  it('sends nothing while the card fields have not arrived', async () => {
    open(WITH_CARD, () => new Promise(() => {}));
    document.querySelector('input[value="CREDIT_CARD"]').click();
    submit();
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('Os campos do cartão ainda não carregaram.'),
    );
    expect(request).not.toHaveBeenCalled();
  });

  it('erases the security code after an attempt, and keeps the rest to be corrected', async () => {
    answer(new ApiError({ status: 400, code: 'payment.invalid_card', write: true }));
    open(WITH_CARD);
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('Não foi possível usar este cartão'),
    );
    expect(input('checkout-cardSecurityCode').value).toBe('');
    expect(input('checkout-cardNumber').value).toBe('4111 1111 1111 1111');
  });
});

describe('a refusal', () => {
  it('of the document is shown at its field', async () => {
    answer(new ApiError({ status: 400, code: 'payment.invalid_payer_document', write: true }));
    open();
    submit();
    await vi.waitFor(() =>
      expect(input('checkout-payerDocument').getAttribute('aria-invalid')).toBe('true'),
    );
    expect(onPayment).not.toHaveBeenCalled();
  });

  it.each([
    ['payment.in_progress', 409],
    ['payment.plan_already_in_force', 409],
    ['payment.method_unavailable', 422],
    ['payment.card_required', 400],
  ])('%s has the page read again, and is not sent again', async (code, status) => {
    answer(new ApiError({ status, code, write: true }));
    open();
    submit();
    await vi.waitFor(() => expect(onStale).toHaveBeenCalledExactlyOnceWith(code));
    expect(sent()).toHaveLength(1);
    expect(onPayment).not.toHaveBeenCalled();
  });

  it('of every purchase says that nothing was charged, and looks for none', async () => {
    answer(new ApiError({ status: 503, code: 'payment.purchases_unavailable', write: true }));
    open();
    submit();
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('A contratação está indisponível agora'),
    );
    expect(document.body.textContent).toContain('Nada foi cobrado.');
    expect(request).toHaveBeenCalledOnce();
  });

  it('that takes the page off the screen draws nothing', async () => {
    leavesPage.mockReturnValue(true);
    answer(new ApiError({ status: 403, code: 'tenant.suspended', write: true }));
    open();
    submit();
    await vi.waitFor(() => expect(leavesPage).toHaveBeenCalled());
    await vi.waitFor(() =>
      expect(document.querySelector('button[type="submit"]').disabled).toBe(false),
    );
    expect(document.querySelector('.alert')).toBeNull();
    expect(onPayment).not.toHaveBeenCalled();
    expect(onStale).not.toHaveBeenCalled();
  });
});

describe('an answer that was lost', () => {
  const LOST = () => networkError({ write: true });
  const old = () => entry({ id: KNOWN, status: 'EXPIRED' });

  it.each([
    ['an open charge', () => [entry(), old()]],
    ['a charge that did not exist before', () => [entry({ status: 'DECLINED' }), old()]],
  ])('follows %s found in the history, without sending again', async (_, history) => {
    answer(LOST(), history());
    open();
    submit();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledExactlyOnceWith(history()[0]));
    expect(sent()).toHaveLength(1);
  });

  it.each([
    ['cannot be read as a payment', { id: 'x' }],
    [
      'says the result could not be stored',
      new ApiError({ status: 503, code: 'payment.result_not_stored', write: true }),
    ],
    [
      'says the purchase was not decided',
      new ApiError({ status: 503, code: 'payment.purchase_not_decided', write: true }),
    ],
  ])('is also one that %s', async (_, purchase) => {
    const found = entry({ status: 'CREATED' });
    answer(purchase, [found]);
    open();
    submit();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledExactlyOnceWith(found));
    expect(sent()).toHaveLength(1);
  });

  it('leaves the doubt written when no new charge appears, and checks again when asked', async () => {
    answer(LOST(), [old()], [old()], [entry(), old()]);
    open();
    submit();
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain('nenhuma cobrança nova aparece'),
    );
    expect(onPayment).not.toHaveBeenCalled();

    button('Verificar de novo').click();
    await vi.waitFor(() => expect(request).toHaveBeenCalledTimes(3));
    await vi.waitFor(() => expect(button('Verificar de novo').disabled).toBe(false));
    expect(onPayment).not.toHaveBeenCalled();

    button('Verificar de novo').click();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledOnce());
    expect(sent()).toHaveLength(1);
  });

  it('does not say that no charge appeared when the history could not be read', async () => {
    answer(LOST(), networkError());
    open();
    submit();
    await vi.waitFor(() =>
      expect(document.body.textContent).toContain(
        'não foi possível conferir se a cobrança foi criada',
      ),
    );
    expect(document.body.textContent).not.toContain('nenhuma cobrança nova aparece');
  });

  it('is sent again with the same key when the person decides to', async () => {
    answer(LOST(), [old()], [old()]);
    open();
    submit();
    await vi.waitFor(() => expect(button('Verificar de novo')).toBeDefined());
    submit();
    await vi.waitFor(() => expect(sent()).toHaveLength(2));
    expect(sent()[1][1].idempotencyKey).toBe(sent()[0][1].idempotencyKey);
  });
});
