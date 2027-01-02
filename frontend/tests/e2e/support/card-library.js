/**
 * Uma substituta da biblioteca do PagBank que cifra o cartão, para os testes não dependerem da
 * rede.
 *
 * Ela cifra de verdade (RSA de 2048 bits, com a chave pública que a página lhe entrega) e só quem
 * tem a chave privada, criada aqui a cada execução, lê o que saiu. Uma substituta que devolvesse um
 * texto fixo deixaria passar a falha que mais importa: a página enviar o cartão em claro, ou cifrar
 * com uma chave que não é a que o backend informou.
 *
 * O texto cifrado segue um formato próprio dos testes: o do PagBank só o PagBank abre. O que isto
 * não prova, portanto, é que a biblioteca oficial funciona na página; essa prova é da homologação
 * em sandbox.
 */
import { constants, generateKeyPairSync, privateDecrypt } from 'node:crypto';
import { CARD_LIBRARY_ADDRESS } from '../../../src/features/checkout/card-library.js';

const keys = generateKeyPairSync('rsa', {
  modulusLength: 2048,
  publicKeyEncoding: { type: 'spki', format: 'der' },
  privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
});

/** A chave que o backend simulado informa em `payment-options`. */
export const CARD_PUBLIC_KEY = keys.publicKey.toString('base64');

/**
 * O script servido no lugar do oficial. Roda no navegador, sem nada deste módulo, e assina o mesmo
 * contrato: `PagSeguro.encryptCard` síncrona, com `encryptedCard`, `hasErrors` e `errors`.
 */
function fakeLibrary() {
  /** A posição e o tamanho do módulo em uma chave RSA de 2048 bits no formato SPKI. */
  const MODULUS = { start: 33, length: 256 };
  const toNumber = (bytes) =>
    BigInt(`0x${[...bytes].map((byte) => byte.toString(16).padStart(2, '0')).join('')}`);

  /**
   * O preenchimento do PKCS #1, com bytes sorteados: cifrar duas vezes o mesmo dá textos diferentes.
   */
  function pad(message) {
    const filling = crypto.getRandomValues(new Uint8Array(MODULUS.length - message.length - 3));
    return [0, 2, ...filling.map((byte) => byte || 1), 0, ...message];
  }

  function encrypt(text, publicKey) {
    const der = Uint8Array.from(atob(publicKey), (char) => char.charCodeAt(0));
    const modulus = toNumber(der.slice(MODULUS.start, MODULUS.start + MODULUS.length));
    const message = toNumber(pad(new TextEncoder().encode(text)));
    // Elevado a 65537, que é 2^16 + 1: dezesseis quadrados e uma multiplicação.
    let power = message;
    for (let square = 0; square < 16; square += 1) {
      power = (power * power) % modulus;
    }
    const sealed = ((power * message) % modulus).toString(16).padStart(MODULUS.length * 2, '0');
    return btoa(String.fromCharCode(...sealed.match(/../g).map((hex) => Number.parseInt(hex, 16))));
  }

  window.PagSeguro = {
    encryptCard: ({ publicKey, ...card }) =>
      // O oficial recusa por conta própria o que a página aceitou; este número faz o mesmo aqui.
      card.number === '4000000000000002'
        ? { hasErrors: true, errors: [{ code: 'INVALID_NUMBER', message: card.number }] }
        : { hasErrors: false, errors: [], encryptedCard: encrypt(JSON.stringify(card), publicKey) },
  };
}

/**
 * Serve a substituta no endereço oficial.
 *
 * @param {import('@playwright/test').Page} page
 * @returns {Promise<{ available: boolean, requests: () => number }>} `available` em false faz o
 *   endereço falhar, como sob um bloqueador de conteúdo; `requests` conta os pedidos do script
 */
export async function simulateCardLibrary(page) {
  let requests = 0;
  const library = { available: true, requests: () => requests };
  await page.route(CARD_LIBRARY_ADDRESS, (route) => {
    requests += 1;
    return library.available
      ? route.fulfill({ contentType: 'text/javascript', body: `(${fakeLibrary})();` })
      : route.abort('blockedbyclient');
  });
  return library;
}

/**
 * Abre um cartão cifrado com a chave privada dos testes.
 *
 * @param {string} encrypted o que a página enviou
 * @returns {object} o cartão como a biblioteca o recebeu
 */
export function openCard(encrypted) {
  const padded = privateDecrypt(
    { key: keys.privateKey, padding: constants.RSA_NO_PADDING },
    Buffer.from(encrypted, 'base64'),
  );
  return JSON.parse(padded.subarray(padded.indexOf(0, 2) + 1).toString('utf8'));
}
