/**
 * A biblioteca do provedor: carregada uma vez, só do endereço publicado, e sem deixar passar o que
 * ela escreve sobre o cartão. Aqui ela é falsa; o que se confere é o que a interface faz com ela.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  CHECKOUT_CONTENT_SECURITY_POLICY,
  DOCUMENT_CONTENT_SECURITY_POLICY,
} from '../../content-security-policy.js';
import { CARD_LIBRARY_ADDRESS } from '../../src/features/checkout/card-library.js';

const CARD = {
  number: '4111111111111111',
  expMonth: '12',
  expYear: '2030',
  securityCode: '123',
  holder: 'ANA TESTE',
};

/** O módulo guarda a biblioteca carregada: cada teste recebe um novo. */
let library;

const script = () => document.head.querySelector('script');

beforeEach(async () => {
  vi.resetModules();
  library = await import('../../src/features/checkout/card-library.js');
});

afterEach(() => {
  delete window.PagSeguro;
  document.head.replaceChildren();
  vi.useRealTimers();
});

/** Carrega com uma função de cifrar que responde isto, e com o que mais a biblioteca tiver. */
async function loaded(encryptCard, others = {}) {
  const loading = library.loadCardLibrary();
  window.PagSeguro = { encryptCard, ...others };
  script().dispatchEvent(new Event('load'));
  return loading;
}

describe('loadCardLibrary', () => {
  it('asks the published address, and nothing before it is called', async () => {
    expect(script()).toBeNull();
    await loaded(vi.fn());
    expect(script().src).toBe(
      'https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js',
    );
  });

  it('loads once, however many times it is asked', async () => {
    const first = library.loadCardLibrary();
    const second = library.loadCardLibrary();
    expect(document.head.querySelectorAll('script')).toHaveLength(1);
    window.PagSeguro = { encryptCard: vi.fn() };
    script().dispatchEvent(new Event('load'));
    expect(await first).toBe(await second);
    expect(await library.loadCardLibrary()).toBe(await first);
    expect(document.head.querySelectorAll('script')).toHaveLength(1);
  });

  it.each([
    ['the script fails', () => script().dispatchEvent(new Event('error'))],
    ['the address answers something else', () => script().dispatchEvent(new Event('load'))],
    [
      'the library came without the function that encrypts',
      () => {
        window.PagSeguro = { authenticate3DS: vi.fn() };
        script().dispatchEvent(new Event('load'));
      },
    ],
  ])('fails when %s, and a new attempt asks again', async (_, happen) => {
    const failed = library.loadCardLibrary();
    happen();
    await expect(failed).rejects.toThrow(/card library/);
    expect(script()).toBeNull();

    await expect(loaded(vi.fn())).resolves.toBeDefined();
  });

  it('does not wait forever', async () => {
    vi.useFakeTimers();
    const failed = library.loadCardLibrary();
    const refusal = expect(failed).rejects.toThrow(/too long/);
    await vi.advanceTimersByTimeAsync(library.LOADING_LIMIT_MS);
    await refusal;
    expect(script()).toBeNull();
  });
});

describe('the address of the library', () => {
  it('is the only file of another origin that the policy of the page allows', () => {
    const scripts = CHECKOUT_CONTENT_SECURITY_POLICY.split('; ')
      .find((directive) => directive.startsWith('script-src '))
      .split(' ')
      .slice(1);

    expect(scripts).toEqual(["'self'", CARD_LIBRARY_ADDRESS]);
    expect(DOCUMENT_CONTENT_SECURITY_POLICY).not.toContain('pagseguro');
  });
});

describe('encrypt', () => {
  it('gives the card to the library with the key, and answers what it encrypted', async () => {
    const encryptCard = vi.fn().mockReturnValue({ hasErrors: false, encryptedCard: 'CIFRADO' });
    const { encrypt } = await loaded(encryptCard);

    expect(encrypt(CARD, 'CHAVE')).toEqual({ encrypted: 'CIFRADO' });
    expect(encryptCard).toHaveBeenCalledExactlyOnceWith({ publicKey: 'CHAVE', ...CARD });
  });

  it.each([
    [['INVALID_NUMBER'], ['cardNumber']],
    [['INVALID_EXPIRATION_MONTH', 'INVALID_EXPIRATION_YEAR'], ['cardExpiry']],
    [
      ['INVALID_SECURITY_CODE', 'INVALID_HOLDER'],
      ['cardSecurityCode', 'cardHolder'],
    ],
    // A chave não é algo que a pessoa possa corrigir.
    [['INVALID_PUBLIC_KEY'], []],
    [['SOMETHING_NEW'], []],
  ])('translates the refusal %j into the fields %j', async (codes, fields) => {
    const errors = codes.map((code) => ({ code, message: `refused ${CARD.number}` }));
    const { encrypt } = await loaded(() => ({ hasErrors: true, errors }));
    expect(encrypt(CARD, 'CHAVE')).toEqual({ fields });
  });

  it.each([
    [
      'throws',
      () => {
        throw new Error(`bad card ${CARD.number}`);
      },
    ],
    ['answers nothing', () => undefined],
    ['answers no encrypted card', () => ({ hasErrors: false })],
  ])('encrypts nothing and repeats nothing when the library %s', async (_, encryptCard) => {
    const { encrypt } = await loaded(encryptCard);
    expect(encrypt(CARD, 'CHAVE')).toEqual({ fields: [] });
  });
});

describe('authenticate', () => {
  const ID = '3DS_0000000F-0000-4000-8000-00000000001F';
  const REQUEST = {
    session: 'SESSAO',
    environment: 'SANDBOX',
    encryptedCard: 'CIFRADO',
    amountCents: 4990,
    cardholder: {
      name: 'Ana Teste',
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
  };
  const ask = async (authenticate3DS, { setUp = vi.fn(), onChallenge = vi.fn() } = {}) => {
    const { authenticate } = await loaded(vi.fn(), { setUp, authenticate3DS });
    return authenticate({ ...REQUEST, onChallenge });
  };

  it('opens the session and sends the purchase in the documented form', async () => {
    const calls = [];
    const setUp = vi.fn(() => calls.push('setUp'));
    const authenticate3DS = vi.fn(async () => {
      calls.push('authenticate3DS');
      return { status: 'AUTH_FLOW_COMPLETED', authenticationStatus: 'AUTHENTICATED', id: ID };
    });

    await expect(ask(authenticate3DS, { setUp })).resolves.toEqual({ id: ID });
    expect(calls).toEqual(['setUp', 'authenticate3DS']);
    expect(setUp).toHaveBeenCalledExactlyOnceWith({ session: 'SESSAO', env: 'SANDBOX' });
    expect(authenticate3DS).toHaveBeenCalledExactlyOnceWith({
      data: {
        customer: {
          name: 'Ana Teste',
          email: 'ana@exemplo.com',
          phones: [{ country: '55', area: '11', number: '987654321', type: 'MOBILE' }],
        },
        paymentMethod: { type: 'DEBIT_CARD', installments: 1, card: { encrypted: 'CIFRADO' } },
        amount: { value: 4990, currency: 'BRL' },
        billingAddress: {
          street: 'Avenida de Exemplo',
          number: '100',
          city: 'São Paulo',
          regionCode: 'SP',
          country: 'BRA',
          postalCode: '01311300',
        },
        dataOnly: false,
      },
      beforeChallenge: expect.any(Function),
    });
  });

  it('goes on when the bank did not confirm, because it is the provider that decides', async () => {
    const answer = { status: 'AUTH_FLOW_COMPLETED', authenticationStatus: 'NOT_AUTHENTICATED' };
    await expect(ask(async () => ({ ...answer, id: ID }))).resolves.toEqual({ id: ID });
  });

  it.each([
    ['AUTH_NOT_SUPPORTED', 'NOT_SUPPORTED'],
    ['CHANGE_PAYMENT_METHOD', 'ANOTHER_METHOD'],
    ['REQUIRE_CHALLENGE', 'FAILED'],
    ['SOMETHING_NEW', 'FAILED'],
    ['AUTH_FLOW_COMPLETED', 'FAILED'],
    ['constructor', 'FAILED'],
  ])('reads %s without an identifier as %s', async (status, reason) => {
    await expect(ask(async () => ({ status }))).resolves.toEqual({ reason });
  });

  it('uses no identifier of a path that did not reach the end', async () => {
    const answer = { status: 'CHANGE_PAYMENT_METHOD', id: ID };
    await expect(ask(async () => answer)).resolves.toEqual({ reason: 'ANOTHER_METHOD' });
  });

  it.each([
    ['answers nothing', { authenticate3DS: async () => undefined }],
    [
      'refuses, repeating the data of who pays',
      {
        authenticate3DS: async () => {
          throw new Error(`invalid ${REQUEST.cardholder.email}`);
        },
      },
    ],
    [
      'refuses the session',
      {
        setUp: () => {
          throw new Error('SESSAO');
        },
      },
    ],
    ['came without the function', { authenticate3DS: undefined }],
  ])('fails, and repeats nothing, when the library %s', async (_, library) => {
    const { authenticate3DS, ...others } = { authenticate3DS: vi.fn(), ...library };
    await expect(ask(authenticate3DS, others)).resolves.toEqual({ reason: 'FAILED' });
  });

  it.each([
    [' Banco de Teste ', 'Banco de Teste'],
    [undefined, null],
    [{ name: 'Banco' }, null],
    ['   ', null],
    ['x'.repeat(61), null],
  ])('tells who asks for the confirmation: %j', async (issuer, shown) => {
    const open = vi.fn();
    const onChallenge = vi.fn();
    const authenticate3DS = async ({ beforeChallenge }) => {
      beforeChallenge({ brand: 'visa', issuer, open });
      return { status: 'AUTH_FLOW_COMPLETED', id: ID };
    };

    await ask(authenticate3DS, { onChallenge });
    expect(onChallenge).toHaveBeenCalledExactlyOnceWith({ issuer: shown, open });
    // Quem abre a janela do banco é a tela, quando a pessoa manda.
    expect(open).not.toHaveBeenCalled();
  });
});
