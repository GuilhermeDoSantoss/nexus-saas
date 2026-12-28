/**
 * Cancellation of work whose answer is no longer wanted.
 *
 * A screen starts a request and, before the answer arrives, the person types another search term,
 * asks for another page or leaves the organization. The first answer must not be drawn: it
 * describes a question nobody is asking anymore, and drawn late it would overwrite the right one.
 * The helpers here make that rule mechanical instead of something each screen has to remember.
 *
 * A cancelled piece of work ends by throwing the reason of its `AbortSignal`, by default an
 * `AbortError`. That is not a failure to report: callers test it with {@link isCancellation} and
 * simply stop.
 */

/**
 * Whether a thrown value is a cancellation rather than a failure.
 *
 * Recognized by name, not by `instanceof`: the error of an aborted signal may be created by
 * another realm (a frame, or the runtime under the test environment), where `DOMException` is a
 * different constructor.
 *
 * @param {unknown} cause what a cancelled request or task threw
 * @returns {boolean} true for an `AbortError`
 */
export function isCancellation(cause) {
  return (
    typeof cause === 'object' &&
    cause !== null &&
    /** @type {{ name?: unknown }} */ (cause).name === 'AbortError'
  );
}

/**
 * The error a cancelled task ends with.
 *
 * @param {string} message why the work was cancelled; for whoever debugs, never shown
 * @returns {DOMException} an `AbortError`
 */
export function cancellation(message) {
  return new DOMException(message, 'AbortError');
}

/**
 * A controller that aborts as soon as any of the given signals does, with that signal's reason.
 *
 * Written by hand instead of `AbortSignal.any` because that method is newer than the browsers the
 * build targets. The listeners on every source are removed as soon as one of them aborts, so a
 * long-lived signal (the one of an organization scope) does not accumulate a listener per request;
 * callers that finish normally call `release()` for the same reason.
 *
 * @param {Array<AbortSignal | null | undefined>} signals the signals to follow; absent ones are ignored
 * @returns {{ signal: AbortSignal, release: () => void }} the combined signal, and a function that
 *   stops following the sources once the work is over
 */
export function anySignal(signals) {
  const controller = new AbortController();
  const detach = new AbortController();
  for (const source of signals) {
    if (!source) {
      continue;
    }
    if (source.aborted) {
      controller.abort(source.reason);
      detach.abort();
      break;
    }
    source.addEventListener(
      'abort',
      () => {
        controller.abort(source.reason);
        // The first abort decides; the other sources are no longer followed.
        detach.abort();
      },
      { signal: detach.signal },
    );
  }
  return { signal: controller.signal, release: () => detach.abort() };
}

/**
 * Waits for work that several callers share, without letting one of them cancel it for the others.
 *
 * A caller that no longer wants the answer stops waiting; the work goes on for whoever still does.
 *
 * @template T
 * @param {Promise<T>} work the work being waited for
 * @param {AbortSignal} [signal] ends this wait, and only this wait, when aborted
 * @returns {Promise<T>} what the work resolved, or a rejection with the reason of the signal
 */
export async function unlessAborted(work, signal) {
  if (!signal) {
    return work;
  }
  signal.throwIfAborted();
  /** @type {() => void} */
  let stop = () => {};
  const aborted = new Promise((_resolve, reject) => {
    stop = () => reject(signal.reason);
    signal.addEventListener('abort', stop, { once: true });
  });
  try {
    return await Promise.race([work, aborted]);
  } finally {
    signal.removeEventListener('abort', stop);
  }
}

/**
 * Runs tasks of which only the most recent matters.
 *
 * Each call to `run` cancels the task started by the previous call and guarantees that the older
 * task never delivers a result, even when its answer had already arrived and was only waiting to
 * be handed over. Used wherever a newer question replaces an older one: search boxes, filters and
 * page changes of a list.
 *
 * @returns {{
 *   run: <T>(task: (signal: AbortSignal) => Promise<T>) => Promise<T>,
 *   cancel: () => void,
 * }} `run` resolves with the task's result or throws a cancellation when a newer task replaced
 *   it; `cancel` cancels the task in flight without starting another
 */
export function createLatestOnly() {
  /** @type {AbortController | null} */
  let current = null;

  function cancel() {
    current?.abort(cancellation('A newer request replaced this one'));
    current = null;
  }

  async function run(task) {
    cancel();
    const controller = new AbortController();
    current = controller;
    // Ends the wait as soon as the task is replaced, even when the task ignores its signal.
    const replaced = new Promise((_resolve, reject) => {
      controller.signal.addEventListener('abort', () => reject(controller.signal.reason), {
        once: true,
      });
    });
    try {
      const result = await Promise.race([task(controller.signal), replaced]);
      // The task may have finished just before being replaced: a replaced task has no result
      // to give.
      controller.signal.throwIfAborted();
      return result;
    } catch (cause) {
      // A replaced task that failed for another reason is still a replaced task.
      if (controller.signal.aborted) {
        throw controller.signal.reason;
      }
      throw cause;
    } finally {
      if (current === controller) {
        current = null;
      }
    }
  }

  return { run, cancel };
}
