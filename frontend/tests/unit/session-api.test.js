/** O contrato da sessão na interface: ler, sair e o endereço de logout do provedor. */
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { onSessionLost } from '../../src/shared/api/http-client.js';
import {
  ENTRY_PATH,
  providerSignOutTarget,
  readSession,
  signOut,
} from '../../src/shared/api/session-api.js';

const SESSION = {
  identityId: '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a',
  displayName: 'Bruno Lima',
  firstAccess: false,
  identityProviderLogoutUrl:
    'https://id.example.com/realms/nexus/protocol/openid-connect/logout?client_id=nexus-bff',
};

const problem = (status, code) =>
  new Response(JSON.stringify({ status, code }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=token-1; path=/';
  vi.stubGlobal('fetch', vi.fn());
});

describe('readSession', () => {
  it('answers the session of a signed-in person', async () => {
    fetch.mockResolvedValue(
      new Response(JSON.stringify(SESSION), { headers: { 'Content-Type': 'application/json' } }),
    );

    await expect(readSession()).resolves.toEqual({ signedIn: true, session: SESSION });
    expect(fetch.mock.calls[0][0]).toBe('/app/api/v1/session');
  });

  it('answers "signed out" for a visitor who never signed in', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.authentication_required'));

    await expect(readSession()).resolves.toEqual({ signedIn: false, expired: false });
  });

  it('tells a session that ended by its limits from a visitor without one', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));

    await expect(readSession()).resolves.toEqual({ signedIn: false, expired: true });
  });

  it.each([403, 429, 500, 503])(
    'throws on %i instead of treating it as signed out',
    async (status) => {
      fetch.mockResolvedValue(problem(status, 'some.code'));

      await expect(readSession()).rejects.toMatchObject({ status });
    },
  );
});

describe('signOut', () => {
  it('posts to the logout route with the CSRF token', async () => {
    fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await signOut();

    const [path, options] = fetch.mock.calls[0];
    expect(path).toBe('/app/logout');
    expect(options.method).toBe('POST');
    expect(options.headers['X-XSRF-TOKEN']).toBe('token-1');
  });

  it('treats a session that already expired as signed out', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));

    await expect(signOut()).resolves.toBeUndefined();
  });

  it('reports a refusal, because the person is still signed in', async () => {
    // Uma resposta nova por requisição: o cliente repete uma vez depois desta recusa.
    fetch.mockImplementation(async () => problem(403, 'auth.csrf_rejected'));

    await expect(signOut()).rejects.toMatchObject({ status: 403, code: 'auth.csrf_rejected' });
  });
});

describe('the calls that expect to find no session', () => {
  it.each([
    ['readSession', readSession],
    ['signOut', signOut],
  ])('%s does not announce a lost session: 401 is an answer here', async (_name, call) => {
    const heard = vi.fn();
    const stopListening = onSessionLost(heard);
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));

    await call();
    stopListening();

    expect(heard).not.toHaveBeenCalled();
  });
});

describe('providerSignOutTarget', () => {
  it('accepts the http(s) address published by the backend', () => {
    expect(providerSignOutTarget(SESSION)).toBe(SESSION.identityProviderLogoutUrl);
    expect(
      providerSignOutTarget({
        ...SESSION,
        identityProviderLogoutUrl: 'http://localhost:8081/logout',
      }),
    ).toBe('http://localhost:8081/logout');
  });

  it.each([
    'javascript:alert(document.cookie)',
    'data:text/html,<script>alert(1)</script>',
    'vbscript:msgbox(1)',
    'file:///etc/passwd',
    '/relative/path',
    '',
    undefined,
    null,
  ])('falls back to the entry page for %s', (identityProviderLogoutUrl) => {
    expect(providerSignOutTarget({ ...SESSION, identityProviderLogoutUrl })).toBe(ENTRY_PATH);
  });

  it('falls back to the entry page when there is no session', () => {
    expect(providerSignOutTarget(null)).toBe(ENTRY_PATH);
  });
});
