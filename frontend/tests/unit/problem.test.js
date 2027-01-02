/** Transformar qualquer resposta de falha do backend em um tipo de erro só. */
import { describe, expect, it } from 'vitest';
import {
  ApiError,
  BODILESS_REFUSAL_CODE,
  DEPENDENCY_UNAVAILABLE_CODE,
  NETWORK_ERROR_CODE,
  TIMEOUT_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
  networkError,
  timeoutError,
  isAnnouncedSessionLoss,
  toApiError,
  unreadableBodyError,
} from '../../src/shared/api/problem.js';

/** Uma resposta Problem Details, como o backend a escreve. */
function problemResponse(status, body, headers = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/problem+json', ...headers },
  });
}

describe('isAnnouncedSessionLoss', () => {
  const sessionEnded = () => new ApiError({ status: 401, code: 'auth.session_expired' });

  it('is true for a session loss the page is announcing', () => {
    const error = sessionEnded();
    error.sessionLossAnnounced = true;

    expect(isAnnouncedSessionLoss(error)).toBe(true);
  });

  it('is false while nobody announced it: the component must say it', () => {
    expect(isAnnouncedSessionLoss(sessionEnded())).toBe(false);
  });

  it.each([[new TypeError('x')], [{ sessionLossAnnounced: true }], [null], [undefined]])(
    'is false for what is not an error of the API (%o)',
    (value) => {
      expect(isAnnouncedSessionLoss(value)).toBe(false);
    },
  );
});

describe('toApiError', () => {
  /** O que um servidor responde a um `HEAD` recusado: os cabeçalhos da recusa e nenhum corpo. */
  const bodiless = (status, headers = {}) =>
    new Response(null, {
      status,
      headers: { 'Content-Type': 'application/problem+json', ...headers },
    });

  it('trusts the status of a refusal that has no body by definition', async () => {
    const error = await toApiError(
      bodiless(404, { 'X-Correlation-Id': '0f8fad5b-d9cb-469f-a165-70867728950e' }),
      { bodiless: true },
    );

    expect(error).toMatchObject({
      status: 404,
      code: BODILESS_REFUSAL_CODE,
      correlationId: '0f8fad5b-d9cb-469f-a165-70867728950e',
    });
  });

  it('keeps the wait of a rate limit that came without a body', async () => {
    const error = await toApiError(bodiless(429, { 'Retry-After': '12' }), { bodiless: true });

    expect(error).toMatchObject({ status: 429, retryAfterSeconds: 12 });
  });

  it('does not trust a bodiless refusal the application did not write', async () => {
    // A página de um proxy: o status dela não diz nada sobre o que a aplicação responderia.
    const error = await toApiError(
      new Response(null, { status: 404, headers: { 'Content-Type': 'text/html' } }),
      { bodiless: true },
    );

    expect(error.code).toBe(UNEXPECTED_RESPONSE_CODE);
  });

  it('still calls an empty body unexpected when the request was to have one', async () => {
    const error = await toApiError(bodiless(404));

    expect(error.code).toBe(UNEXPECTED_RESPONSE_CODE);
  });

  it('reads status, code, detail and correlation id from a problem document', async () => {
    const error = await toApiError(
      problemResponse(409, {
        type: '/problems/conflict',
        title: 'Conflict',
        status: 409,
        detail: 'The resource changed.',
        code: 'request.precondition_failed',
        correlationId: '0f8fad5b-d9cb-469f-a165-70867728950e',
      }),
    );

    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({
      status: 409,
      code: 'request.precondition_failed',
      detail: 'The resource changed.',
      correlationId: '0f8fad5b-d9cb-469f-a165-70867728950e',
      details: [],
    });
  });

  it('keeps the per-field validation errors', async () => {
    const details = [{ field: 'name', code: 'required' }];

    const error = await toApiError(
      problemResponse(422, { code: 'request.validation_failed', details }),
    );

    expect(error.details).toEqual(details);
  });

  it('falls back to the correlation id of the header', async () => {
    const error = await toApiError(
      problemResponse(
        503,
        { code: 'platform.dependency_unavailable' },
        { 'X-Correlation-Id': 'corr-from-header' },
      ),
    );

    expect(error.correlationId).toBe('corr-from-header');
  });

  it('prefers the correlation id of the problem document to the one of the header', async () => {
    const error = await toApiError(
      problemResponse(
        403,
        { code: 'access.denied', correlationId: 'corr-from-body' },
        { 'X-Correlation-Id': 'corr-from-header' },
      ),
    );

    expect(error.correlationId).toBe('corr-from-body');
  });

  it.each([
    ['markup', '<img src=x onerror=alert(1)>'],
    ['a value shorter than the backend issues', 'abc'],
    ['a value longer than the backend issues', 'a'.repeat(65)],
    ['a value that starts with a separator', '-0f8fad5b-d9cb'],
    ['a value with a space', 'corr 0001 0002'],
  ])('shows no support code when the header carries %s', async (_case, value) => {
    // O código de suporte é mostrado à pessoa, então só o formato do próprio backend é repassado.
    const error = await toApiError(
      problemResponse(500, { code: 'platform.internal_error' }, { 'X-Correlation-Id': value }),
    );

    expect(error.correlationId).toBeNull();
  });

  it('falls back to the header when the correlation id of the document is malformed', async () => {
    const error = await toApiError(
      problemResponse(
        500,
        { code: 'platform.internal_error', correlationId: '<b>x</b>' },
        { 'X-Correlation-Id': 'corr-from-header' },
      ),
    );

    expect(error.correlationId).toBe('corr-from-header');
  });

  it('shows no support code of a success whose header is malformed', () => {
    const response = new Response('<html>', {
      status: 200,
      headers: { 'X-Correlation-Id': '<script>' },
    });

    expect(unreadableBodyError(response).correlationId).toBeNull();
  });

  it('does not parse an answer that is not a problem document', async () => {
    const response = new Response('<html><body>Bad gateway</body></html>', {
      status: 502,
      headers: { 'Content-Type': 'text/html', 'X-Correlation-Id': 'corr-of-proxy' },
    });

    const error = await toApiError(response);

    expect(error).toMatchObject({
      status: 502,
      code: UNEXPECTED_RESPONSE_CODE,
      correlationId: 'corr-of-proxy',
    });
  });

  it('survives a body that claims to be a problem document and is not JSON', async () => {
    const response = new Response('not json', {
      status: 500,
      headers: { 'Content-Type': 'application/problem+json' },
    });

    const error = await toApiError(response);

    expect(error).toMatchObject({ status: 500, code: UNEXPECTED_RESPONSE_CODE });
  });

  it('ignores members of the wrong type instead of trusting them', async () => {
    const error = await toApiError(
      problemResponse(400, { code: 42, detail: { a: 1 }, details: 'x' }),
    );

    expect(error).toMatchObject({ code: UNEXPECTED_RESPONSE_CODE, detail: '', details: [] });
  });
});

describe('the wait asked by the server', () => {
  it.each([
    ['12', 12],
    ['1', 1],
    [' 30 ', 30],
  ])('reads Retry-After %j as %i seconds', async (header, seconds) => {
    const error = await toApiError(
      problemResponse(429, { code: 'request.rate_limited' }, { 'Retry-After': header }),
    );

    expect(error.retryAfterSeconds).toBe(seconds);
  });

  it.each([
    ['a date, the form this API does not use', 'Wed, 21 Oct 2026 07:28:00 GMT'],
    ['zero', '0'],
    ['a negative number', '-5'],
    ['a fraction', '1.5'],
    ['a number too large to be a wait', '999999'],
    ['text', 'soon'],
  ])('reads %s as no indication', async (_case, header) => {
    const error = await toApiError(
      problemResponse(429, { code: 'request.rate_limited' }, { 'Retry-After': header }),
    );

    expect(error.retryAfterSeconds).toBeNull();
  });

  it('is absent when the header is absent', async () => {
    const error = await toApiError(
      problemResponse(503, { code: 'platform.dependency_unavailable' }),
    );

    expect(error.retryAfterSeconds).toBeNull();
  });
});

describe('outcome of a state-changing request', () => {
  it.each([0, 200, 201, 500, 502, 503, 504])('is unknown at status %i', (status) => {
    expect(new ApiError({ status, code: 'x', write: true }).outcomeUnknown).toBe(true);
  });

  it.each([400, 401, 403, 404, 409, 412, 413, 422, 428, 429])(
    'is known at status %i: a refusal does nothing',
    (status) => {
      expect(new ApiError({ status, code: 'x', write: true }).outcomeUnknown).toBe(false);
    },
  );

  it('is known for the unavailability the application reports: nothing was changed', async () => {
    // O contrato OpenAPI o diz para toda operação que responde 503.
    const error = await toApiError(problemResponse(503, { code: DEPENDENCY_UNAVAILABLE_CODE }), {
      write: true,
    });

    expect(error.outcomeUnknown).toBe(false);
  });

  it('is known when a purchase is refused for want of a provider: nothing was charged', async () => {
    const error = await toApiError(
      problemResponse(503, { code: 'payment.purchases_unavailable' }),
      { write: true },
    );

    expect(error.outcomeUnknown).toBe(false);
  });

  // Nestas duas a cobrança pode existir no provedor: dizer que nada mudou convidaria a pagar de
  // novo.
  it.each(['payment.result_not_stored', 'payment.purchase_not_decided'])(
    'stays unknown for %s, which may have left a charge behind',
    async (code) => {
      const error = await toApiError(problemResponse(503, { code }), { write: true });

      expect(error.outcomeUnknown).toBe(true);
    },
  );

  it('stays unknown for a 503 the application did not write', async () => {
    // Um proxy na frente da aplicação também responde 503, e não tem como saber o que foi gravado.
    const proxyPage = new Response('<html>Service Unavailable</html>', {
      status: 503,
      headers: { 'Content-Type': 'text/html' },
    });

    expect((await toApiError(proxyPage, { write: true })).outcomeUnknown).toBe(true);
  });

  it('stays unknown for another server failure that carries the same code', () => {
    const error = new ApiError({ status: 500, code: DEPENDENCY_UNAVAILABLE_CODE, write: true });

    expect(error.outcomeUnknown).toBe(true);
  });

  it.each([0, 200, 500, 503])('is never unknown for a read (status %i)', (status) => {
    expect(new ApiError({ status, code: 'x' }).outcomeUnknown).toBe(false);
  });

  it('is carried by every error the client builds for a change', async () => {
    const response = new Response('<html>', { status: 200 });

    expect(networkError({ write: true }).outcomeUnknown).toBe(true);
    expect(timeoutError({ write: true }).outcomeUnknown).toBe(true);
    expect(unreadableBodyError(response, { write: true }).outcomeUnknown).toBe(true);
    expect(
      (await toApiError(new Response('', { status: 502 }), { write: true })).outcomeUnknown,
    ).toBe(true);
  });
});

describe('networkError', () => {
  it('is an ApiError with status 0', () => {
    expect(networkError()).toMatchObject({
      status: 0,
      code: NETWORK_ERROR_CODE,
      correlationId: null,
      outcomeUnknown: false,
    });
  });
});

describe('timeoutError', () => {
  it('is an ApiError with status 0 and a code of its own', () => {
    expect(timeoutError()).toMatchObject({
      status: 0,
      code: TIMEOUT_ERROR_CODE,
      outcomeUnknown: false,
    });
  });
});
