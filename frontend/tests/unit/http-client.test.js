/**
 * The single HTTP client: same origin, CSRF token on state-changing requests only, and one error
 * type for every failure.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { API_BASE_PATH, request, send } from '../../src/shared/api/http-client.js';
import {
  ApiError,
  NETWORK_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
} from '../../src/shared/api/problem.js';

const json = (body, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

/** Expires every cookie of the test document. */
function clearCookies() {
  for (const pair of document.cookie.split(';')) {
    const name = pair.split('=')[0].trim();
    if (name) {
      document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`;
    }
  }
}

beforeEach(() => {
  clearCookies();
  vi.stubGlobal('fetch', vi.fn());
});

afterEach(() => {
  clearCookies();
});

describe('send', () => {
  it('reads with the session cookie of this origin and without the CSRF token', async () => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(json({ ok: true }));

    const body = await send('/app/api/v1/session');

    expect(body).toEqual({ ok: true });
    const [path, options] = fetch.mock.calls[0];
    expect(path).toBe('/app/api/v1/session');
    expect(options.method).toBe('GET');
    expect(options.credentials).toBe('same-origin');
    expect(options.headers).toEqual({ Accept: 'application/json' });
    expect(options.body).toBeUndefined();
  });

  it.each(['POST', 'PUT', 'PATCH', 'DELETE'])('sends the CSRF token on %s', async (method) => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await send('/app/logout', { method });

    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch.mock.calls[0][1].headers['X-XSRF-TOKEN']).toBe('token-1');
  });

  it('asks the backend for a token before the first state-changing request', async () => {
    fetch.mockImplementationOnce(async () => {
      document.cookie = 'XSRF-TOKEN=issued; path=/';
      return json({}, 401);
    });
    fetch.mockResolvedValueOnce(new Response(null, { status: 204 }));

    await send('/app/logout', { method: 'POST' });

    expect(fetch).toHaveBeenCalledTimes(2);
    expect(fetch.mock.calls[0][0]).toBe(`${API_BASE_PATH}/session`);
    expect(fetch.mock.calls[1][1].headers['X-XSRF-TOKEN']).toBe('issued');
  });

  it('still sends the request when no token can be obtained, and lets the backend refuse it', async () => {
    fetch.mockRejectedValueOnce(new TypeError('offline'));
    fetch.mockResolvedValueOnce(
      new Response(JSON.stringify({ code: 'auth.csrf_rejected' }), {
        status: 403,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    await expect(send('/app/logout', { method: 'POST' })).rejects.toMatchObject({
      status: 403,
      code: 'auth.csrf_rejected',
    });
    expect(fetch.mock.calls[1][1].headers).not.toHaveProperty('X-XSRF-TOKEN');
  });

  it('sends a body as JSON', async () => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(json({ id: 1 }, 201));

    await send('/app/api/v1/organizations', { method: 'POST', body: { name: 'Aurora' } });

    const options = fetch.mock.calls[0][1];
    expect(options.headers['Content-Type']).toBe('application/json');
    expect(options.body).toBe('{"name":"Aurora"}');
  });

  it('answers null when there is no content', async () => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(new Response(null, { status: 204 }));

    await expect(send('/app/logout', { method: 'POST' })).resolves.toBeNull();
  });

  // The last three start with a single slash and still resolve to another host: the browser
  // reads a backslash as a slash and drops tabs and line breaks before resolving.
  it.each([
    'https://attacker.example/app/api/v1/session',
    '//attacker.example/x',
    'app/api/v1/session',
    '/\\attacker.example/x',
    '/\t/attacker.example/x',
    '/\n/attacker.example/x',
  ])('refuses to call %j', async (path) => {
    await expect(send(path, { method: 'POST' })).rejects.toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it('turns a problem document into an ApiError', async () => {
    fetch.mockResolvedValue(
      new Response(JSON.stringify({ code: 'access.denied', correlationId: 'c-1' }), {
        status: 403,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    const failure = await send('/app/api/v1/organizations').catch((error) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({ status: 403, code: 'access.denied', correlationId: 'c-1' });
  });

  it('turns a success that is not JSON into an ApiError with the real status', async () => {
    fetch.mockResolvedValue(
      new Response('<html>gateway</html>', {
        status: 200,
        headers: { 'Content-Type': 'text/html', 'X-Correlation-Id': 'c-2' },
      }),
    );

    const failure = await send('/app/api/v1/session').catch((error) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      status: 200,
      code: UNEXPECTED_RESPONSE_CODE,
      correlationId: 'c-2',
    });
  });

  it('lets a cancellation during the reading of the body surface as an abort', async () => {
    const response = json({});
    vi.spyOn(response, 'json').mockRejectedValue(new DOMException('Aborted', 'AbortError'));
    fetch.mockResolvedValue(response);

    await expect(send('/app/api/v1/session')).rejects.toMatchObject({ name: 'AbortError' });
  });

  it('turns the absence of an answer into an ApiError with status 0', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));

    await expect(send('/app/api/v1/session')).rejects.toMatchObject({
      status: 0,
      code: NETWORK_ERROR_CODE,
    });
  });

  it('lets a cancelled request surface as an abort, not as a network failure', async () => {
    fetch.mockRejectedValue(new DOMException('Aborted', 'AbortError'));

    await expect(send('/app/api/v1/session')).rejects.toMatchObject({ name: 'AbortError' });
  });

  it('passes the abort signal on', async () => {
    const controller = new AbortController();
    fetch.mockResolvedValue(json({}));

    await send('/app/api/v1/session', { signal: controller.signal });

    expect(fetch.mock.calls[0][1].signal).toBe(controller.signal);
  });
});

describe('request', () => {
  it('prefixes the browser API base path', async () => {
    fetch.mockResolvedValue(json({}));

    await request('/session');

    expect(fetch.mock.calls[0][0]).toBe('/app/api/v1/session');
  });
});
