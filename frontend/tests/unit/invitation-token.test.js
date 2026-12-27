/**
 * The invitation token is read from the fragment of the address, the part a browser never sends
 * to a server, and from nowhere else.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { invitationTokenIn } from '../../src/features/members/invitation-token.js';

/** A token of the right form, built so that no literal in this file looks like a secret. */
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
    // Two tokens: which one a reader takes would be a guess, so neither is taken.
    ['two tokens', `#token=${TOKEN}&token=${TOKEN}`],
  ])('answers null for %s', (_, hash) => {
    expect(invitationTokenIn(hash)).toBeNull();
  });
});
