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

const WITH_DEBIT = {
  environment: 'SANDBOX',
  methods: [
    { method: 'PIX', cardPublicKey: null },
    { method: 'CREDIT_CARD', cardPublicKey: 'CHAVE' },
    { method: 'DEBIT_CARD', cardPublicKey: 'CHAVE' },
  ],
};
/** Os dados que o banco exige, como a pessoa os digita. */
const CARDHOLDER = {
  'checkout-payerEmail': 'ana@exemplo.com',
  'checkout-payerPhone': '(11) 98765-4321',
  'checkout-billingPostalCode': '01311-300',
  'checkout-billingState': 'SP',
  'checkout-billingCity': 'São Paulo',
  'checkout-billingStreet': 'Avenida de Exemplo',
  'checkout-billingNumber': '100',
};
const AUTHENTICATION = '3DS_0000000F-0000-4000-8000-00000000001F';
const SESSION = { session: 'SESSAO', expiresAt: '2027-01-12T14:30:00Z' };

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
let authenticate;
let reload;
/** O que a abertura da confirmação do banco responde. */
let session;

/** Responde a contratação e, depois dela, as leituras do histórico, uma a uma. */
function answer(purchase, ...histories) {
  request.mockImplementation(async (resource, { method = 'GET' } = {}) => {
    const written = resource === '/card-authentications' ? session : purchase;
    const next = method === 'POST' ? written : histories.shift();
    if (next instanceof Error) {
      throw next;
    }
    return Array.isArray(next) ? { items: next, nextCursor: null } : next;
  });
}

/** As contratações enviadas. */
const sent = () =>
  request.mock.calls.filter(
    ([resource, options]) => options?.method === 'POST' && resource === '/payments',
  );
const input = (id) => document.getElementById(id);
const button = (text) =>
  [...document.querySelectorAll('button')].find((candidate) => candidate.textContent === text);
const plain = (node) => node.textContent.replaceAll('\u00a0', ' ');

/** Põe a contratação na página. */
function open(
  options = PIX_ONLY,
  loadLibrary = async () => ({ encrypt, authenticate }),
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
      reload,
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
async function chooseCard(method = 'CREDIT_CARD') {
  const choice = document.querySelector(`input[value="${method}"]`);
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
  authenticate = vi.fn().mockResolvedValue({ id: AUTHENTICATION });
  reload = vi.fn();
  session = SESSION;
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

describe('a debit card, which the bank confirms first', () => {
  const panel = () => document.querySelector('[aria-labelledby="authentication-title"]');
  const title = () => document.getElementById('authentication-title')?.textContent;
  const form = () => document.querySelector('form');
  const sessionsAsked = () =>
    request.mock.calls.filter(([resource]) => resource === '/card-authentications');

  /** Escolhe o débito, preenche tudo e envia. */
  async function buy(fields = {}) {
    open(WITH_DEBIT);
    await chooseCard('DEBIT_CARD');
    submit({ ...CARD, ...CARDHOLDER, ...fields });
  }

  /** Faz o banco pedir a confirmação, e devolve como a biblioteca termina. */
  function challenge(issuer = 'Banco de Teste') {
    const window = { open: vi.fn(), finish: () => {} };
    authenticate.mockImplementation(
      ({ onChallenge }) =>
        new Promise((resolve) => {
          window.finish = resolve;
          onChallenge({ issuer, open: window.open });
        }),
    );
    return window;
  }

  it('tells before the choice that the bank may ask for it, only when it may', () => {
    open(WITH_DEBIT);
    expect(document.body.textContent).toContain('O banco pode pedir uma confirmação.');
    document.body.replaceChildren();
    open({
      environment: 'SIMULATED',
      methods: [{ method: 'DEBIT_CARD', cardPublicKey: null }],
    });
    expect(document.body.textContent).not.toContain('O banco pode pedir uma confirmação.');
  });

  it('asks who pays only for debit, and keeps nothing from one card to the other', async () => {
    open(WITH_DEBIT);
    await chooseCard();
    expect(input('checkout-payerEmail')).toBeNull();
    input('checkout-cardNumber').value = '4111 1111 1111 1111';

    await chooseCard('DEBIT_CARD');
    expect(input('checkout-payerEmail')).not.toBeNull();
    expect(input('checkout-cardNumber').value).toBe('');
    input('checkout-payerEmail').value = 'ana@exemplo.com';

    await chooseCard();
    expect(input('checkout-payerEmail')).toBeNull();
    expect(input('checkout-cardNumber').value).toBe('');
  });

  it('is charged with the confirmation, and who pays is told only to the bank', async () => {
    encrypt.mockReturnValueOnce({ encrypted: 'PARA-COBRAR' });
    encrypt.mockReturnValueOnce({ encrypted: 'PARA-CONFIRMAR' });
    const charged = payment({ method: 'DEBIT_CARD', status: 'CONFIRMED' });
    answer(charged);
    await buy();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledExactlyOnceWith(charged));

    expect(authenticate).toHaveBeenCalledExactlyOnceWith({
      session: 'SESSAO',
      environment: 'SANDBOX',
      encryptedCard: 'PARA-CONFIRMAR',
      amountCents: 4990,
      cardholder: {
        name: expect.stringMatching(/^ana teste$/i),
        email: 'ana@exemplo.com',
        phone: { area: '11', number: '987654321' },
        address: {
          street: 'Avenida de Exemplo',
          number: '100',
          city: 'São Paulo',
          state: 'SP',
          postalCode: '01311300',
        },
      },
      onChallenge: expect.any(Function),
    });
    expect(sent()).toHaveLength(1);
    expect(sent()[0][1].body.card).toEqual({
      encrypted: 'PARA-COBRAR',
      holderName: expect.stringMatching(/^ana teste$/i),
      authenticationId: AUTHENTICATION,
    });
    const everything = JSON.stringify(request.mock.calls);
    for (const told of ['4111', 'exemplo.com', '98765', '01311', 'Avenida', 'SESSAO']) {
      expect(everything, told).not.toContain(told);
    }
  });

  it('asks the bank nothing for credit, nor where the debit is simulated', async () => {
    answer(payment({ method: 'CREDIT_CARD', status: 'CONFIRMED' }));
    open(WITH_DEBIT);
    await chooseCard();
    submit(CARD);
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledOnce());
    expect(sent()[0][1].body.card).not.toHaveProperty('authenticationId');

    document.body.replaceChildren();
    answer(payment({ method: 'DEBIT_CARD', status: 'CONFIRMED' }));
    open({
      environment: 'SIMULATED',
      methods: [{ method: 'DEBIT_CARD', cardPublicKey: null }],
    });
    submit();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledTimes(2));
    expect(sent()[1][1].body).not.toHaveProperty('card');
    expect(sessionsAsked()).toHaveLength(0);
    expect(authenticate).not.toHaveBeenCalled();
  });

  it.each([
    ['checkout-payerPhone', '11987654321', '(11) 98765-4321'],
    ['checkout-billingPostalCode', '01311300', '01311-300'],
  ])('writes %s as it is read, while it is typed', async (id, typed, shown) => {
    open(WITH_DEBIT);
    await chooseCard('DEBIT_CARD');
    input(id).value = typed;
    input(id).dispatchEvent(new Event('input'));
    expect(input(id).value).toBe(shown);
  });

  it('shows what is missing at its field, the card first, and asks the bank nothing', async () => {
    await buy({ 'checkout-payerEmail': 'ana', 'checkout-billingNumber': '' });
    await vi.waitFor(() =>
      expect(input('checkout-payerEmail').getAttribute('aria-invalid')).toBe('true'),
    );
    expect(input('checkout-billingNumber').getAttribute('aria-invalid')).toBe('true');
    expect(input('checkout-cardNumber').getAttribute('aria-invalid')).not.toBe('true');
    expect(document.activeElement).toBe(input('checkout-payerEmail'));

    submit({ ...CARD, 'checkout-cardNumber': '4111 1111 1111 1112' });
    await vi.waitFor(() => expect(document.activeElement).toBe(input('checkout-cardNumber')));
    expect(request).not.toHaveBeenCalled();
  });

  it('says alone that the library did not load, without complaining of absent fields', async () => {
    open(WITH_DEBIT, async () => {
      throw new Error('card library');
    });
    document.querySelector('input[value="DEBIT_CARD"]').click();
    await vi.waitFor(() => expect(button('Tentar novamente')).toBeDefined());
    submit();
    await vi.waitFor(() =>
      expect(form().textContent).toContain('Os campos do cartão ainda não carregaram'),
    );
    expect(form().textContent).not.toContain('Informe');
    expect(request).not.toHaveBeenCalled();
    expect(document.querySelectorAll('[aria-invalid="true"]')).toHaveLength(0);
  });

  it('takes the place of the form, and opens the bank only when the person goes on', async () => {
    const bank = challenge();
    answer(payment({ method: 'DEBIT_CARD', status: 'CONFIRMED' }));
    await buy();
    await vi.waitFor(() => expect(title()).toBe('Seu banco quer confirmar que é você'));
    expect(panel().hidden).toBe(false);
    expect(form().hidden).toBe(true);
    expect(panel().textContent).toContain('Banco de Teste vai pedir');
    expect(document.activeElement.id).toBe('authentication-title');
    // O código de segurança não espera na página pela resposta do banco.
    expect(input('checkout-cardSecurityCode').value).toBe('');
    expect(bank.open).not.toHaveBeenCalled();
    expect(sent()).toHaveLength(0);

    button('Continuar no banco').click();
    expect(bank.open).toHaveBeenCalledOnce();
    expect(title()).toBe('Conclua a confirmação do banco');
    expect(document.activeElement.id).toBe('authentication-title');

    bank.finish({ id: AUTHENTICATION });
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledOnce());
    expect(panel().hidden).toBe(true);
  });

  it('says that the payment is on its way while the charge is not answered', async () => {
    let charge;
    request.mockImplementation((resource) =>
      resource === '/payments'
        ? new Promise((resolve) => {
            charge = resolve;
          })
        : Promise.resolve(SESSION),
    );
    await buy();
    await vi.waitFor(() => expect(title()).toBe('Enviando o pagamento'));
    // Daqui em diante desistir não desfaz nada, e a tela não oferece.
    expect(panel().querySelector('button')).toBeNull();
    charge(payment({ method: 'DEBIT_CARD', status: 'CONFIRMED' }));
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledOnce());
  });

  it('names no bank when the library does not know it', async () => {
    challenge(null);
    answer(payment());
    await buy();
    await vi.waitFor(() => expect(panel().textContent).toContain('O banco do cartão vai pedir'));
  });

  it.each([
    ['NOT_SUPPORTED', 'Este cartão não faz débito pela internet'],
    ['ANOTHER_METHOD', 'O débito com este cartão não foi aceito'],
    ['FAILED', 'Não foi possível confirmar a compra com o banco'],
  ])('%s charges nothing and gives the form back', async (reason, shown) => {
    authenticate.mockResolvedValue({ reason });
    answer(payment());
    await buy();
    await vi.waitFor(() => expect(form().textContent).toContain(shown));
    expect(form().textContent).toContain('Nada foi cobrado');
    expect(form().hidden).toBe(false);
    expect(panel().hidden).toBe(true);
    expect(sent()).toHaveLength(0);
    expect(input('checkout-payerEmail').value).toBe('ana@exemplo.com');
  });

  it.each([
    [
      'the provider opens none',
      new ApiError({ status: 503, code: 'payment.card_authentication_unavailable', write: true }),
    ],
    [
      'the database is away',
      new ApiError({ status: 503, code: 'platform.dependency_unavailable', write: true }),
    ],
    ['the answer was lost', networkError({ write: true })],
    ['the answer cannot be read', {}],
  ])('charges nothing, and leaves no doubt, when %s', async (_, answered) => {
    session = answered;
    answer(payment());
    await buy();
    await vi.waitFor(() =>
      expect(form().textContent).toContain('A confirmação do banco está indisponível agora'),
    );
    expect(button('Verificar de novo')).toBeUndefined();
    expect(authenticate).not.toHaveBeenCalled();
    expect(request).toHaveBeenCalledOnce();
  });

  it('reads the page again when debit is no longer offered', async () => {
    session = new ApiError({ status: 422, code: 'payment.method_unavailable', write: true });
    answer(payment());
    await buy();
    await vi.waitFor(() =>
      expect(onStale).toHaveBeenCalledExactlyOnceWith('payment.method_unavailable'),
    );
    expect(sent()).toHaveLength(0);
  });

  it('given up before the bank opens, charges nothing and keeps the form', async () => {
    const bank = challenge();
    answer(payment());
    await buy();
    await vi.waitFor(() => expect(button('Desistir')).toBeDefined());
    button('Desistir').click();
    await vi.waitFor(() => expect(form().hidden).toBe(false));
    expect(reload).not.toHaveBeenCalled();
    expect(document.activeElement.type).toBe('submit');
    expect(input('checkout-payerEmail').value).toBe('ana@exemplo.com');
    expect(document.querySelector('.nx-toast').textContent).toContain('Nada foi cobrado.');

    // A biblioteca ainda responde, e a resposta não vale mais.
    bank.finish({ id: AUTHENTICATION });
    await new Promise((resolve) => {
      setTimeout(resolve, 20);
    });
    expect(sent()).toHaveLength(0);
    expect(onPayment).not.toHaveBeenCalled();
  });

  it('given up, is not said to have charged nothing beside the result of the next one', async () => {
    challenge();
    const pix = payment();
    answer(pix);
    await buy();
    await vi.waitFor(() => expect(button('Desistir')).toBeDefined());
    button('Desistir').click();
    await vi.waitFor(() => expect(document.querySelector('.nx-toast')).not.toBeNull());

    document.querySelector('input[value="PIX"]').click();
    submit();
    await vi.waitFor(() => expect(onPayment).toHaveBeenCalledExactlyOnceWith(pix));
    expect(document.querySelector('.nx-toast')).toBeNull();
  });

  it('given up while the session opens, never calls the bank', async () => {
    let opened;
    let signal;
    request.mockImplementation((_resource, options) => {
      ({ signal } = options);
      return new Promise((resolve) => {
        opened = resolve;
      });
    });
    await buy();
    await vi.waitFor(() => expect(opened).toBeDefined());
    button('Desistir').click();
    await vi.waitFor(() => expect(form().hidden).toBe(false));
    expect(signal.aborted).toBe(true);
    opened(SESSION);
    await new Promise((resolve) => {
      setTimeout(resolve, 20);
    });
    expect(authenticate).not.toHaveBeenCalled();
  });

  it('a challenge that arrives after giving up is not shown', async () => {
    let arrive;
    authenticate.mockImplementation(({ onChallenge }) => {
      arrive = () => onChallenge({ issuer: null, open: vi.fn() });
      return new Promise(() => {});
    });
    answer(payment());
    await buy();
    await vi.waitFor(() => expect(arrive).toBeDefined());
    button('Desistir').click();
    await vi.waitFor(() => expect(form().hidden).toBe(false));
    arrive();
    expect(panel().hidden).toBe(true);
  });

  it('given up with the window of the bank open, reads the whole page again', async () => {
    challenge();
    answer(payment());
    await buy();
    await vi.waitFor(() => expect(button('Continuar no banco')).toBeDefined());
    button('Continuar no banco').click();
    button('Desistir').click();
    expect(reload).toHaveBeenCalledOnce();
    expect(sent()).toHaveLength(0);
  });

  it.each([
    ['by the time of the server', '2027-01-12T14:10:00Z', 10],
    ['never beyond the longest session', '2099-01-01T00:00:00Z', 30],
    ['after the longest one when the clocks disagree', '2027-01-12T13:00:00Z', 30],
    ['after the longest one when it seems to end at once', '2027-01-12T14:00:00Z', 30],
  ])('ends with the session, %s', async (_, expiresAt, minutes) => {
    session = { ...SESSION, expiresAt };
    challenge();
    answer(payment());
    open(WITH_DEBIT);
    await chooseCard('DEBIT_CARD');
    vi.useFakeTimers();
    try {
      submit({ ...CARD, ...CARDHOLDER });
      await vi.advanceTimersByTimeAsync(minutes * 60_000 - 1000);
      expect(panel().hidden).toBe(false);
      await vi.advanceTimersByTimeAsync(2000);
      expect(panel().hidden).toBe(true);
      expect(form().textContent).toContain('O tempo para confirmar com o banco acabou');
      expect(sent()).toHaveLength(0);
    } finally {
      vi.useRealTimers();
    }
  });

  it.each([
    [
      'refused',
      async () => authenticate.mockResolvedValue({ reason: 'FAILED' }),
      async () => {},
      'O novo pedido não foi enviado. Motivo: Não foi possível confirmar a compra com o banco.',
    ],
    [
      'given up',
      async () => challenge(),
      async () => {
        await vi.waitFor(() => expect(button('Desistir')).toBeDefined());
        button('Desistir').click();
      },
      'O novo pedido não foi enviado.',
    ],
  ])(
    '%s after a lost answer, does not say of that one that nothing was charged',
    async (_, prepare, finish, note) => {
      const old = entry({ id: KNOWN, status: 'EXPIRED' });
      answer(networkError({ write: true }), [old]);
      await buy();
      await vi.waitFor(() => expect(button('Verificar de novo')).toBeDefined());

      await prepare();
      submit({ ...CARD, ...CARDHOLDER });
      await finish();
      await vi.waitFor(() => expect(form().textContent).toContain(note));
      expect(form().textContent).not.toContain('Nada foi cobrado');
      expect(button('Verificar de novo')).toBeDefined();
      expect(sent()).toHaveLength(1);
    },
  );
});
