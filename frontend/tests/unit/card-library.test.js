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

/** Carrega com uma função de cifrar que responde isto. */
async function loaded(encryptCard) {
  const loading = library.loadCardLibrary();
  window.PagSeguro = { encryptCard };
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
