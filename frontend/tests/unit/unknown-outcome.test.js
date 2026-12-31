/**
 * As duas partes comuns do tratamento de uma alteração sem confirmação: quando o caso é este, e a
 * leitura do estado real com prazo próprio.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  networkError,
  timeoutError,
  unreadableBodyError,
} from '../../src/shared/api/problem.js';
import {
  STATE_READING_LIMIT_MS,
  isOutcomeUnknown,
  readRealState,
} from '../../src/shared/api/unknown-outcome.js';
import { isCancellation } from '../../src/shared/utils/cancellation.js';

describe('isOutcomeUnknown', () => {
  it.each([
    ['no answer', networkError({ write: true })],
    ['an answer that took too long', timeoutError({ write: true })],
    [
      'the application saying that it does not know',
      new ApiError({ status: 500, code: 'platform.outcome_unknown', write: true }),
    ],
    [
      'a success that cannot be read',
      unreadableBodyError(new Response('<html>', { status: 201 }), { write: true }),
    ],
  ])('is true for a change that ended with %s', (_, error) => {
    expect(isOutcomeUnknown(error)).toBe(true);
  });

  it.each([
    ['a read without an answer', networkError()],
    ['a refusal', new ApiError({ status: 409, code: 'project.archived', write: true })],
    [
      'the unavailability that changed nothing',
      new ApiError({ status: 503, code: 'platform.dependency_unavailable', write: true }),
    ],
    ['a defect of the interface', new TypeError('x')],
    ['nothing', undefined],
  ])('is false for %s', (_, error) => {
    expect(isOutcomeUnknown(error)).toBe(false);
  });
});

describe('readRealState', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('hands over what was read and leaves no timer behind', async () => {
    await expect(readRealState(() => Promise.resolve('DONE'))).resolves.toBe('DONE');
    expect(vi.getTimerCount()).toBe(0);
  });

  it('hands over the failure of the read and leaves no timer behind', async () => {
    const failure = networkError();

    await expect(readRealState(() => Promise.reject(failure))).rejects.toBe(failure);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('interrupts a read that hangs, and does not pass it off as a cancellation', async () => {
    const reading = readRealState(
      (signal) =>
        new Promise((_, reject) => {
          signal.addEventListener('abort', () => reject(signal.reason));
        }),
    ).catch((error) => error);

    await vi.advanceTimersByTimeAsync(STATE_READING_LIMIT_MS);

    const error = await reading;
    expect(error).toMatchObject({ name: 'TimeoutError' });
    expect(isCancellation(error)).toBe(false);
  });

  it('waits less than a change does: whoever reads has already waited for it', () => {
    expect(STATE_READING_LIMIT_MS).toBeLessThan(30_000);
  });
});
