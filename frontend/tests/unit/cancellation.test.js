/** Auxiliares de cancelamento: uma resposta que ninguém mais espera nunca é entregue. */
import { describe, expect, it, vi } from 'vitest';
import {
  anySignal,
  cancellation,
  createLatestOnly,
  isCancellation,
  unlessAborted,
} from '../../src/shared/utils/cancellation.js';

/** Uma promise resolvida de fora, que faz as vezes de uma requisição em andamento. */
function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe('isCancellation', () => {
  it('recognizes the abort of a signal and the error built here', () => {
    const controller = new AbortController();
    controller.abort();

    expect(isCancellation(controller.signal.reason)).toBe(true);
    expect(isCancellation(cancellation('replaced'))).toBe(true);
  });

  it.each([
    ['a failure', new Error('boom')],
    ['a timeout', new DOMException('too slow', 'TimeoutError')],
    ['nothing', undefined],
  ])('does not take %s for a cancellation', (_case, cause) => {
    expect(isCancellation(cause)).toBe(false);
  });
});

describe('anySignal', () => {
  it('aborts with the reason of the first source that aborts', () => {
    const first = new AbortController();
    const second = new AbortController();
    const linked = anySignal([first.signal, second.signal]);
    const reason = cancellation('second');

    second.abort(reason);

    expect(linked.signal.aborted).toBe(true);
    expect(linked.signal.reason).toBe(reason);
  });

  it('is born aborted when a source already was', () => {
    const reason = cancellation('earlier');

    const linked = anySignal([new AbortController().signal, AbortSignal.abort(reason)]);

    expect(linked.signal.aborted).toBe(true);
    expect(linked.signal.reason).toBe(reason);
  });

  it('ignores absent sources', () => {
    const linked = anySignal([undefined, null]);

    expect(linked.signal.aborted).toBe(false);
  });

  it('stops following its sources once released', () => {
    const source = new AbortController();
    const linked = anySignal([source.signal]);

    linked.release();
    source.abort();

    expect(linked.signal.aborted).toBe(false);
  });

  it('stops following the other sources as soon as one aborts', () => {
    // O escopo de uma organização vive mais do que as requisições dele: uma que esgotou o tempo não
    // pode deixar um ouvinte nele.
    const scope = new AbortController();
    const timeout = new AbortController();
    const listening = vi.spyOn(scope.signal, 'addEventListener');
    anySignal([scope.signal, timeout.signal]);
    const [, , options] = listening.mock.calls[0];
    expect(options.signal.aborted).toBe(false);

    timeout.abort();

    // O ouvinte foi registrado para viver até este sinal abortar.
    expect(options.signal.aborted).toBe(true);
  });

  it('leaves no listener on the sources after one that was already aborted', () => {
    const scope = new AbortController();
    const listening = vi.spyOn(scope.signal, 'addEventListener');

    anySignal([scope.signal, AbortSignal.abort()]);

    expect(listening.mock.calls[0][2].signal.aborted).toBe(true);
  });
});

describe('createLatestOnly', () => {
  it('delivers the result of a task nothing replaced', async () => {
    const latest = createLatestOnly();

    await expect(latest.run(async () => 'page 1')).resolves.toBe('page 1');
  });

  it('cancels the task in flight when another starts, and never delivers its result', async () => {
    const latest = createLatestOnly();
    const older = deferred();
    let olderSignal;

    const first = latest.run((signal) => {
      olderSignal = signal;
      return older.promise;
    });
    const second = latest.run(async () => 'newer');
    // A resposta mais antiga chega depois de ter sido substituída, como faria uma lenta.
    older.resolve('older');

    await expect(second).resolves.toBe('newer');
    await expect(first).rejects.toSatisfy(isCancellation);
    expect(olderSignal.aborted).toBe(true);
  });

  it('withholds a replaced result even from a task that ignores its signal', async () => {
    const latest = createLatestOnly();
    const older = deferred();

    const first = latest.run(() => older.promise);
    older.resolve('already arrived');
    const second = latest.run(async () => 'newer');

    await expect(first).rejects.toSatisfy(isCancellation);
    await expect(second).resolves.toBe('newer');
  });

  it('reports a replaced task that failed as replaced, not as failed', async () => {
    const latest = createLatestOnly();
    const older = deferred();

    const first = latest.run(() => older.promise);
    const second = latest.run(async () => 'newer');
    older.reject(new Error('the connection dropped'));

    await expect(first).rejects.toSatisfy(isCancellation);
    await expect(second).resolves.toBe('newer');
  });

  it('lets the failure of the current task through', async () => {
    const latest = createLatestOnly();
    const failure = new Error('refused');

    await expect(
      latest.run(async () => {
        throw failure;
      }),
    ).rejects.toBe(failure);
  });

  it('cancels the task in flight on request, without starting another', async () => {
    const latest = createLatestOnly();
    const pending = deferred();

    const run = latest.run(() => pending.promise);
    latest.cancel();
    pending.resolve('late');

    await expect(run).rejects.toSatisfy(isCancellation);
  });

  it('keeps working after a cancellation', async () => {
    const latest = createLatestOnly();
    latest.cancel();

    await expect(latest.run(async () => 'again')).resolves.toBe('again');
  });
});

describe('unlessAborted', () => {
  it('delivers what the shared work resolves, with or without a signal', async () => {
    await expect(unlessAborted(Promise.resolve('read'))).resolves.toBe('read');
    await expect(
      unlessAborted(Promise.resolve('read'), new AbortController().signal),
    ).resolves.toBe('read');
  });

  it('lets the failure of the work through', async () => {
    await expect(
      unlessAborted(Promise.reject(new Error('boom')), new AbortController().signal),
    ).rejects.toThrow('boom');
  });

  it('ends one wait without ending the work the others wait for', async () => {
    const work = deferred();
    const controller = new AbortController();
    const reason = cancellation('left');

    const left = unlessAborted(work.promise, controller.signal);
    const stayed = unlessAborted(work.promise, new AbortController().signal);
    controller.abort(reason);
    await expect(left).rejects.toBe(reason);
    work.resolve('read');

    await expect(stayed).resolves.toBe('read');
  });

  it('does not wait at all when the signal was already aborted', async () => {
    const reason = cancellation('earlier');

    await expect(unlessAborted(new Promise(() => {}), AbortSignal.abort(reason))).rejects.toBe(
      reason,
    );
  });

  it('leaves no listener on the signal once the work ended', async () => {
    const controller = new AbortController();
    const removed = vi.spyOn(controller.signal, 'removeEventListener');

    await unlessAborted(Promise.resolve(), controller.signal);

    expect(removed).toHaveBeenCalledWith('abort', expect.any(Function));
  });
});
