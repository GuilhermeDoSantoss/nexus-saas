/** As chaves de idempotência seguem a intenção da pessoa, e não cada requisição. */
import { describe, expect, it } from 'vitest';
import { createIdempotentIntent, newIdempotencyKey } from '../../src/shared/api/idempotency.js';

/** O formato que a API aceita (openapi/nexus-api.yaml, `Idempotency-Key`). */
const ACCEPTED_BY_THE_API = /^[A-Za-z0-9_-]{16,128}$/;

describe('newIdempotencyKey', () => {
  it('has the format the API accepts', () => {
    expect(newIdempotencyKey()).toMatch(ACCEPTED_BY_THE_API);
    expect(newIdempotencyKey()).toHaveLength(32);
  });

  it('is different every time', () => {
    const keys = new Set(Array.from({ length: 200 }, newIdempotencyKey));

    expect(keys.size).toBe(200);
  });
});

describe('createIdempotentIntent', () => {
  it('keeps the key while the same content is sent again', () => {
    const intent = createIdempotentIntent();

    const first = intent.keyFor({ name: 'Aurora', slug: 'aurora' });
    const retry = intent.keyFor({ name: 'Aurora', slug: 'aurora' });

    expect(retry).toBe(first);
  });

  it('issues another key when the content changed: the API refuses a known key with another body', () => {
    const intent = createIdempotentIntent();

    const first = intent.keyFor({ name: 'Aurora', slug: 'aurora' });
    const edited = intent.keyFor({ name: 'Aurora Sul', slug: 'aurora' });

    expect(edited).not.toBe(first);
    expect(edited).toMatch(ACCEPTED_BY_THE_API);
  });

  it('keeps the newer key for a retry of the edited content', () => {
    const intent = createIdempotentIntent();
    intent.keyFor({ name: 'Aurora' });

    const edited = intent.keyFor({ name: 'Aurora Sul' });

    expect(intent.keyFor({ name: 'Aurora Sul' })).toBe(edited);
  });

  it('starts over once the intent was confirmed, so the same content later is a new request', () => {
    const intent = createIdempotentIntent();
    const first = intent.keyFor({ name: 'Aurora' });

    intent.complete();

    expect(intent.keyFor({ name: 'Aurora' })).not.toBe(first);
  });

  it('does not share a key between two intents', () => {
    const one = createIdempotentIntent();
    const other = createIdempotentIntent();

    expect(one.keyFor({ name: 'Aurora' })).not.toBe(other.keyFor({ name: 'Aurora' }));
  });
});
