/**
 * O token do convite é lido do fragmento do endereço, a parte que um navegador nunca envia a um
 * servidor, e de nenhum outro lugar; e o link que entrega um convite é escrito com o token nesse
 * mesmo lugar.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { invitationLink, invitationTokenIn } from '../../src/features/members/invitation-token.js';

/** Um token da forma certa, montado para que nenhum literal deste arquivo pareça um segredo. */
const TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

afterEach(() => {
  window.history.replaceState(null, '', '/');
});

describe('invitationTokenIn', () => {
  it('reads the token of the fragment, with or without the leading mark', () => {
    expect(invitationTokenIn(`#token=${TOKEN}`)).toBe(TOKEN);
    expect(invitationTokenIn(`token=${TOKEN}`)).toBe(TOKEN);
  });

  it('reads the fragment of the page when given none', () => {
    window.history.replaceState(null, '', `/invitation#token=${TOKEN}`);

    expect(invitationTokenIn()).toBe(TOKEN);
  });

  it('never takes a token from the query string, which a browser sends to the server', () => {
    window.history.replaceState(null, '', `/invitation?token=${TOKEN}`);

    expect(invitationTokenIn()).toBeNull();
  });

  it.each([
    ['no fragment', ''],
    ['an empty fragment', '#'],
    ['another parameter', `#invite=${TOKEN}`],
    ['an empty token', '#token='],
    ['a token cut short', `#token=${TOKEN.slice(0, 42)}`],
    ['a token with one character too many', `#token=${TOKEN}A`],
    ['a token with a character outside the alphabet', `#token=${TOKEN.slice(0, 42)}.`],
    ['a token with a space', `#token=${TOKEN.slice(0, 42)}%20`],
    ['a token followed by a line break', `#token=${TOKEN}%0A`],
    // Dois tokens: qual deles um leitor tomaria seria um palpite, então nenhum é tomado.
    ['two tokens', `#token=${TOKEN}&token=${TOKEN}`],
  ])('answers null for %s', (_, hash) => {
    expect(invitationTokenIn(hash)).toBeNull();
  });
});

describe('invitationLink', () => {
  it('writes the token in the fragment of the invitation page', () => {
    expect(invitationLink(TOKEN, 'https://nexus.test')).toBe(
      `https://nexus.test/invitation#token=${TOKEN}`,
    );
  });

  it('uses the origin of the page when given none', () => {
    expect(invitationLink(TOKEN)).toBe(`${window.location.origin}/invitation#token=${TOKEN}`);
  });

  it('never writes the token where a browser would send it to a server', () => {
    const link = new URL(/** @type {string} */ (invitationLink(TOKEN, 'https://nexus.test')));

    expect(link.search).toBe('');
    expect(link.pathname).toBe('/invitation');
    expect(link.hash).toBe(`#token=${TOKEN}`);
  });

  it('is read back as the same token by the page that accepts it', () => {
    const link = new URL(/** @type {string} */ (invitationLink(TOKEN, 'https://nexus.test')));

    expect(invitationTokenIn(link.hash)).toBe(TOKEN);
  });

  it.each([
    ['no token', undefined],
    ['null', null],
    ['an empty text', ''],
    ['a token cut short', TOKEN.slice(0, 42)],
    ['a token with one character too many', `${TOKEN}A`],
    // O que não é um token nunca pode ser vestido de um link que alguém vai abrir.
    ['an address', 'https://example.com/invitation#token=x'],
    ['a token followed by another parameter', `${TOKEN}&next=//example.com`],
    ['an object that prints as a token', { toString: () => TOKEN }],
  ])('answers null for %s', (_, value) => {
    expect(invitationLink(value, 'https://nexus.test')).toBeNull();
  });
});
