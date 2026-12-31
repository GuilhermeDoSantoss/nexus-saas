/**
 * O único cliente HTTP: mesma origem, token de CSRF só no que altera, um tipo de erro para toda
 * falha, espera com limite, requisições condicionais e idempotentes, a única repetição, depois de
 * uma recusa de CSRF, e o aviso de sessão perdida.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  API_BASE_PATH,
  DEFAULT_TIMEOUT_MS,
  onSessionLost,
  request,
  requestVersioned,
  send,
  withQuery,
} from '../../src/shared/api/http-client.js';
import { newIdempotencyKey } from '../../src/shared/api/idempotency.js';
import {
  ApiError,
  NETWORK_ERROR_CODE,
  TIMEOUT_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
} from '../../src/shared/api/problem.js';

const json = (body, status = 200, headers = {}) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json', ...headers },
  });

/** Uma resposta Problem Details como o backend a escreve. */
const problem = (status, code, headers = {}) =>
  new Response(JSON.stringify({ status, code }), {
    status,
    headers: { 'Content-Type': 'application/problem+json', ...headers },
  });

/** Um fetch que nunca responde: termina como o de verdade, quando o sinal dele é abortado. */
const hanging = (_path, { signal }) =>
  new Promise((_resolve, reject) => {
    signal.addEventListener('abort', () => reject(signal.reason), { once: true });
  });

/** Vence todos os cookies do documento de teste. */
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
  vi.useRealTimers();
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
    fetch.mockImplementation(async (path) => {
      if (path === `${API_BASE_PATH}/session`) {
        throw new TypeError('offline');
      }
      return problem(403, 'auth.csrf_rejected');
    });

    await expect(send('/app/logout', { method: 'POST' })).rejects.toMatchObject({
      status: 403,
      code: 'auth.csrf_rejected',
    });
    expect(fetch.mock.calls[1][1].headers).not.toHaveProperty('X-XSRF-TOKEN');
  });

  it.each([
    ['patch', 'PATCH', true],
    ['Delete', 'DELETE', true],
    ['get', 'GET', false],
  ])('sends the method %s as %s', async (given, sent, carriesToken) => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(json({}));

    await send('/app/api/v1/organizations', { method: given });

    const options = fetch.mock.calls[0][1];
    expect(options.method).toBe(sent);
    expect('X-XSRF-TOKEN' in options.headers).toBe(carriesToken);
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

  it('answers null to HEAD, whose answer never has a body to read', async () => {
    // O que um servidor responde a HEAD: os cabeçalhos do GET, inclusive `Content-Type`, e nenhum
    // corpo.
    fetch.mockResolvedValue(
      new Response(null, { status: 200, headers: { 'Content-Type': 'application/json' } }),
    );

    await expect(send('/app/api/v1/session', { method: 'head' })).resolves.toBeNull();
    expect(fetch.mock.calls[0][1].method).toBe('HEAD');
  });

  it('reports a refused HEAD by its status: the refusal has no body to read either', async () => {
    fetch.mockResolvedValue(
      new Response(null, {
        status: 404,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    await expect(send('/app/api/v1/organizations/x', { method: 'HEAD' })).rejects.toMatchObject({
      status: 404,
      code: 'client.refusal_without_body',
    });
  });

  it('still calls a refused GET without a problem document unexpected', async () => {
    fetch.mockResolvedValue(
      new Response(null, {
        status: 404,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    await expect(send('/app/api/v1/organizations/x')).rejects.toMatchObject({
      status: 404,
      code: 'client.unexpected_response',
    });
  });

  // Os três últimos começam com uma barra só e mesmo assim levam a outro host: o navegador lê a
  // barra invertida como barra e descarta tabulações e quebras de linha antes de resolver o
  // endereço.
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
      new Response(JSON.stringify({ code: 'access.denied', correlationId: 'corr-0001' }), {
        status: 403,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );

    const failure = await send('/app/api/v1/organizations').catch((error) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      status: 403,
      code: 'access.denied',
      correlationId: 'corr-0001',
    });
  });

  it('turns a success that is not JSON into an ApiError with the real status', async () => {
    fetch.mockResolvedValue(
      new Response('<html>gateway</html>', {
        status: 200,
        headers: { 'Content-Type': 'text/html', 'X-Correlation-Id': 'corr-0002' },
      }),
    );

    const failure = await send('/app/api/v1/session').catch((error) => error);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({
      status: 200,
      code: UNEXPECTED_RESPONSE_CODE,
      correlationId: 'corr-0002',
    });
  });

  it('lets a cancellation during the reading of the body surface as an abort', async () => {
    const controller = new AbortController();
    const response = json({});
    vi.spyOn(response, 'json').mockImplementation(async () => {
      controller.abort();
      throw new TypeError('the body stream was cut');
    });
    fetch.mockResolvedValue(response);

    await expect(send('/app/api/v1/session', { signal: controller.signal })).rejects.toMatchObject({
      name: 'AbortError',
    });
  });

  it('lets a cancellation during the reading of an error surface as an abort, not as the error', async () => {
    const controller = new AbortController();
    const response = problem(500, 'platform.internal_error');
    vi.spyOn(response, 'json').mockImplementation(async () => {
      controller.abort();
      return { code: 'platform.internal_error' };
    });
    fetch.mockResolvedValue(response);

    await expect(send('/app/api/v1/session', { signal: controller.signal })).rejects.toMatchObject({
      name: 'AbortError',
    });
  });

  it('turns the absence of an answer into an ApiError with status 0', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));

    await expect(send('/app/api/v1/session')).rejects.toMatchObject({
      status: 0,
      code: NETWORK_ERROR_CODE,
    });
  });

  it('cancels the request it sent when the caller cancels, and surfaces the abort', async () => {
    const controller = new AbortController();
    fetch.mockImplementation(hanging);

    const call = send('/app/api/v1/session', { signal: controller.signal });
    controller.abort();

    await expect(call).rejects.toMatchObject({ name: 'AbortError' });
    expect(fetch.mock.calls[0][1].signal.aborted).toBe(true);
  });

  it('ends with the very reason the caller cancelled with', async () => {
    const controller = new AbortController();
    const reason = new DOMException('The organization is no longer on screen', 'AbortError');
    fetch.mockImplementation(hanging);

    const call = send('/app/api/v1/session', { signal: controller.signal });
    controller.abort(reason);

    await expect(call).rejects.toBe(reason);
  });

  it('sends nothing when the request was cancelled before being sent', async () => {
    await expect(
      send('/app/logout', { method: 'POST', signal: AbortSignal.abort() }),
    ).rejects.toMatchObject({ name: 'AbortError' });
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe('time limit', () => {
  it('stops waiting after the default limit and reports a timeout', async () => {
    vi.useFakeTimers();
    fetch.mockImplementation(hanging);
    let failure = null;

    send('/app/api/v1/session').catch((error) => {
      failure = error;
    });
    await vi.advanceTimersByTimeAsync(DEFAULT_TIMEOUT_MS - 1);
    expect(failure).toBeNull();
    await vi.advanceTimersByTimeAsync(1);

    expect(failure).toBeInstanceOf(ApiError);
    expect(failure).toMatchObject({ status: 0, code: TIMEOUT_ERROR_CODE });
    expect(fetch.mock.calls[0][1].signal.aborted).toBe(true);
  });

  it('honours the limit of the call', async () => {
    vi.useFakeTimers();
    fetch.mockImplementation(hanging);
    let failure = null;

    send('/app/api/v1/session', { timeoutMs: 500 }).catch((error) => {
      failure = error;
    });
    await vi.advanceTimersByTimeAsync(500);

    expect(failure).toMatchObject({ code: TIMEOUT_ERROR_CODE });
  });

  it('also limits the reading of the body', async () => {
    vi.useFakeTimers();
    fetch.mockImplementation(async (_path, { signal }) => {
      const response = json({});
      vi.spyOn(response, 'json').mockImplementation(() => hanging(_path, { signal }));
      return response;
    });
    let failure = null;

    send('/app/api/v1/session', { timeoutMs: 500 }).catch((error) => {
      failure = error;
    });
    await vi.advanceTimersByTimeAsync(500);

    expect(failure).toMatchObject({ status: 0, code: TIMEOUT_ERROR_CODE });
  });

  it('leaves no timer behind once the answer arrived', async () => {
    vi.useFakeTimers();
    fetch.mockResolvedValue(json({}));

    await send('/app/api/v1/session');

    expect(vi.getTimerCount()).toBe(0);
  });
});

describe('conditional and idempotent requests', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
  });

  it('sends the entity tag of the read, unchanged, as If-Match', async () => {
    fetch.mockResolvedValue(json({}));

    await send('/app/api/v1/organizations/1', { method: 'PATCH', body: {}, ifMatch: '"3.owner"' });

    expect(fetch.mock.calls[0][1].headers['If-Match']).toBe('"3.owner"');
  });

  it.each([
    ['the wildcard the API answers 428 to', 'PATCH', '*'],
    ['a weak tag, which never matches', 'PATCH', 'W/"3.owner"'],
    ['a tag without quotes', 'PATCH', '3.owner'],
    ['a tag with a space', 'PATCH', '"3 owner"'],
    ['something that is not text', 'PATCH', 3],
    ['a read, which has no version to protect', 'GET', '"3.owner"'],
  ])('refuses If-Match with %s', async (_case, method, ifMatch) => {
    await expect(send('/app/api/v1/organizations/1', { method, ifMatch })).rejects.toThrow(
      TypeError,
    );
    expect(fetch).not.toHaveBeenCalled();
  });

  it('sends the key of the intent as Idempotency-Key', async () => {
    fetch.mockResolvedValue(json({}, 201));
    // Uma chave como a interface as faz, para o cliente ser provado com o formato que vai receber.
    const idempotencyKey = newIdempotencyKey();

    await send('/app/api/v1/organizations', { method: 'POST', body: {}, idempotencyKey });

    expect(fetch.mock.calls[0][1].headers['Idempotency-Key']).toBe(idempotencyKey);
  });

  it.each([
    ['a key shorter than the API accepts', 'POST', 'short-key'],
    ['a key with a character the API refuses', 'POST', '0123456789abcdef+123456789abcdef'],
    ['a key longer than the API accepts', 'POST', 'a'.repeat(129)],
    ['a read, which changes nothing', 'GET', '0123456789abcdef0123456789abcdef'],
  ])('refuses Idempotency-Key with %s', async (_case, method, idempotencyKey) => {
    await expect(send('/app/api/v1/organizations', { method, idempotencyKey })).rejects.toThrow(
      TypeError,
    );
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe('CSRF refusal', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=stale; path=/';
  });

  /** Um backend que recusa o primeiro token e emite outro na leitura da sessão. */
  function backendThatRenewsTheToken(answerOfTheRepetition) {
    let changes = 0;
    fetch.mockImplementation(async (path) => {
      if (path === `${API_BASE_PATH}/session`) {
        document.cookie = 'XSRF-TOKEN=current; path=/';
        return json({});
      }
      changes += 1;
      return changes === 1 ? problem(403, 'auth.csrf_rejected') : answerOfTheRepetition();
    });
  }

  it('repeats the request once, with the token the session read issued', async () => {
    backendThatRenewsTheToken(() => json({ id: 'org-1' }, 201));
    const idempotencyKey = newIdempotencyKey();

    const created = await send('/app/api/v1/organizations', {
      method: 'POST',
      body: { name: 'Aurora' },
      idempotencyKey,
    });

    expect(created).toEqual({ id: 'org-1' });
    expect(fetch.mock.calls.map(([path]) => path)).toEqual([
      '/app/api/v1/organizations',
      `${API_BASE_PATH}/session`,
      '/app/api/v1/organizations',
    ]);
    const [first, , repeated] = fetch.mock.calls.map(([, options]) => options);
    expect(first.headers['X-XSRF-TOKEN']).toBe('stale');
    expect(repeated.headers['X-XSRF-TOKEN']).toBe('current');
    expect(repeated.headers['Idempotency-Key']).toBe(idempotencyKey);
    expect(repeated.body).toBe(first.body);
  });

  it('gives up after one repetition', async () => {
    backendThatRenewsTheToken(() => problem(403, 'auth.csrf_rejected'));

    await expect(send('/app/logout', { method: 'POST' })).rejects.toMatchObject({
      status: 403,
      code: 'auth.csrf_rejected',
    });
    expect(fetch).toHaveBeenCalledTimes(3);
  });

  it.each([
    ['a refusal of another kind', () => problem(403, 'authorization.permission_denied')],
    ['a conflict', () => problem(409, 'project.archived')],
    ['a failure of the server', () => problem(500, 'platform.internal_error')],
    ['an unavailable dependency', () => problem(503, 'platform.dependency_unavailable')],
  ])('never repeats a change after %s', async (_case, answer) => {
    fetch.mockImplementation(async () => answer());

    await expect(send('/app/api/v1/organizations', { method: 'POST' })).rejects.toBeInstanceOf(
      ApiError,
    );
    expect(fetch).toHaveBeenCalledTimes(1);
  });

  it('never repeats a change that got no answer', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));

    await expect(send('/app/api/v1/organizations', { method: 'POST' })).rejects.toMatchObject({
      code: NETWORK_ERROR_CODE,
    });
    expect(fetch).toHaveBeenCalledTimes(1);
  });
});

describe('outcome of a change', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
  });

  it.each([
    ['got no answer', () => Promise.reject(new TypeError('Failed to fetch'))],
    ['failed on the server', async () => problem(500, 'platform.internal_error')],
    ['was answered by a gateway', async () => new Response('<html>', { status: 502 })],
    ['succeeded with a body that cannot be read', async () => new Response('<html>')],
    [
      // Um 201 cortado no caminho: o contrato promete um corpo, e só o 204 vem sem ele.
      'succeeded with nothing where the contract promises a body',
      async () => new Response(null, { status: 201, headers: { 'Content-Length': '0' } }),
    ],
  ])('is unknown when the change %s', async (_case, answer) => {
    fetch.mockImplementation(answer);

    const failure = await send('/app/api/v1/organizations', { method: 'POST' }).catch((e) => e);

    expect(failure.outcomeUnknown).toBe(true);
  });

  it('is known when the application reports itself unavailable: nothing was changed', async () => {
    fetch.mockResolvedValue(problem(503, 'platform.dependency_unavailable'));

    const failure = await send('/app/api/v1/organizations', { method: 'POST' }).catch((e) => e);

    expect(failure).toMatchObject({ status: 503, outcomeUnknown: false });
  });

  it('is unknown when the change timed out', async () => {
    vi.useFakeTimers();
    fetch.mockImplementation(hanging);
    let failure = null;

    send('/app/api/v1/organizations', { method: 'POST', timeoutMs: 100 }).catch((error) => {
      failure = error;
    });
    await vi.advanceTimersByTimeAsync(100);

    expect(failure).toMatchObject({ code: TIMEOUT_ERROR_CODE, outcomeUnknown: true });
  });

  it.each([400, 403, 404, 409, 412, 422, 428, 429])(
    'is known when the change was refused with %i: nothing was done',
    async (status) => {
      fetch.mockResolvedValue(problem(status, 'some.refusal'));

      const failure = await send('/app/api/v1/organizations', { method: 'POST' }).catch((e) => e);

      expect(failure.outcomeUnknown).toBe(false);
    },
  );

  it('is never unknown for a read, which changes nothing', async () => {
    fetch.mockRejectedValue(new TypeError('Failed to fetch'));

    const failure = await send('/app/api/v1/organizations').catch((e) => e);

    expect(failure.outcomeUnknown).toBe(false);
  });
});

describe('lost session', () => {
  const heard = vi.fn();
  let stopListening = () => {};

  beforeEach(() => {
    heard.mockClear();
    stopListening = onSessionLost(heard);
  });

  afterEach(() => {
    stopListening();
  });

  it('is announced once per failed request, and the request still fails', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));

    const failure = await request('/organizations').catch((error) => error);

    expect(failure).toMatchObject({ status: 401, code: 'auth.session_expired' });
    expect(heard).toHaveBeenCalledTimes(1);
    expect(heard).toHaveBeenCalledWith(failure);
  });

  it('marks the error as announced, so a component does not say it a second time', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));

    const failure = await request('/organizations').catch((error) => error);

    expect(failure.sessionLossAnnounced).toBe(true);
  });

  it('leaves the error unmarked when nobody listens: the caller is the one to say it', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));
    stopListening();

    const failure = await request('/organizations').catch((error) => error);

    expect(failure).toMatchObject({ status: 401, sessionLossAnnounced: false });
  });

  it('leaves the error of an expected 401 unmarked', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.authentication_required'));

    const failure = await request('/session', { announceSessionLoss: false }).catch((e) => e);

    expect(failure.sessionLossAnnounced).toBe(false);
  });

  it('is not announced by a call that expects to find no session', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.authentication_required'));

    await expect(request('/session', { announceSessionLoss: false })).rejects.toMatchObject({
      status: 401,
    });
    expect(heard).not.toHaveBeenCalled();
  });

  it.each([403, 404, 500])('is not announced by a %i', async (status) => {
    fetch.mockResolvedValue(problem(status, 'some.failure'));

    await expect(request('/organizations')).rejects.toBeInstanceOf(ApiError);
    expect(heard).not.toHaveBeenCalled();
  });

  it('is no longer announced to a listener that was removed', async () => {
    fetch.mockResolvedValue(problem(401, 'auth.session_expired'));
    stopListening();

    await expect(request('/organizations')).rejects.toMatchObject({ status: 401 });
    expect(heard).not.toHaveBeenCalled();
  });
});

describe('request', () => {
  it('prefixes the browser API base path', async () => {
    fetch.mockResolvedValue(json({}));

    await request('/session');

    expect(fetch.mock.calls[0][0]).toBe('/app/api/v1/session');
  });
});

describe('requestVersioned', () => {
  it('answers the value together with the entity tag of its version', async () => {
    fetch.mockResolvedValue(json({ name: 'Aurora' }, 200, { ETag: '"3.owner"' }));

    await expect(requestVersioned('/organizations/1')).resolves.toEqual({
      value: { name: 'Aurora' },
      etag: '"3.owner"',
    });
    expect(fetch.mock.calls[0][0]).toBe('/app/api/v1/organizations/1');
  });

  it('answers the new tag after a change made on the previous one', async () => {
    document.cookie = 'XSRF-TOKEN=token-1; path=/';
    fetch.mockResolvedValue(json({ name: 'Aurora Sul' }, 200, { ETag: '"4.owner"' }));

    const changed = await requestVersioned('/organizations/1', {
      method: 'PATCH',
      body: { name: 'Aurora Sul' },
      ifMatch: '"3.owner"',
    });

    expect(changed.etag).toBe('"4.owner"');
    expect(fetch.mock.calls[0][1].headers['If-Match']).toBe('"3.owner"');
  });

  it.each([
    ['no entity tag', {}],
    ['a weak entity tag', { ETag: 'W/"3.owner"' }],
    ['an entity tag without quotes', { ETag: '3.owner' }],
  ])(
    'fails when the answer carries %s: the next change could never be accepted',
    async (_c, headers) => {
      fetch.mockResolvedValue(
        json({ name: 'Aurora' }, 200, { 'X-Correlation-Id': 'corr-0009', ...headers }),
      );

      await expect(requestVersioned('/organizations/1')).rejects.toMatchObject({
        status: 200,
        code: UNEXPECTED_RESPONSE_CODE,
        correlationId: 'corr-0009',
      });
    },
  );
});

describe('withQuery', () => {
  it('encodes each value, so none can add a parameter or change the path', () => {
    expect(withQuery('/members', { status: 'ACTIVE', cursor: 'a&limit=100#/x y' })).toBe(
      '/members?status=ACTIVE&cursor=a%26limit%3D100%23%2Fx+y',
    );
  });

  it('leaves out what is absent, and keeps zero and false', () => {
    expect(
      withQuery('/tasks', { status: undefined, assignee: null, search: '', limit: 0, mine: false }),
    ).toBe('/tasks?limit=0&mine=false');
  });

  it('adds nothing when no parameter is present', () => {
    expect(withQuery('/projects', { cursor: null })).toBe('/projects');
  });
});
