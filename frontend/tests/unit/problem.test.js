/** Turning any failed answer of the backend into one error type. */
import { describe, expect, it } from 'vitest';
import {
  ApiError,
  NETWORK_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
  networkError,
  toApiError,
} from '../../src/shared/api/problem.js';

/** A Problem Details response as the backend writes it. */
function problemResponse(status, body, headers = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/problem+json', ...headers },
  });
}

describe('toApiError', () => {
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
        { 'X-Correlation-Id': 'abc' },
      ),
    );

    expect(error.correlationId).toBe('abc');
  });

  it('does not parse an answer that is not a problem document', async () => {
    const response = new Response('<html><body>Bad gateway</body></html>', {
      status: 502,
      headers: { 'Content-Type': 'text/html', 'X-Correlation-Id': 'xyz' },
    });

    const error = await toApiError(response);

    expect(error).toMatchObject({
      status: 502,
      code: UNEXPECTED_RESPONSE_CODE,
      correlationId: 'xyz',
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

describe('networkError', () => {
  it('is an ApiError with status 0', () => {
    expect(networkError()).toMatchObject({
      status: 0,
      code: NETWORK_ERROR_CODE,
      correlationId: null,
    });
  });
});
