/** A page with session data is loaded again when the browser restores it from its history. */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { reloadWhenRestoredFromHistory } from '../../src/shared/utils/page-restore.js';

/**
 * Dispatches `pageshow` the way a browser does.
 *
 * @param {boolean} persisted true for a page restored from the back/forward cache
 * @returns {void}
 */
function showPage(persisted) {
  const event = new Event('pageshow');
  Object.defineProperty(event, 'persisted', { value: persisted });
  window.dispatchEvent(event);
}

afterEach(() => {
  document.documentElement.hidden = false;
});

describe('reloadWhenRestoredFromHistory', () => {
  it('hides and reloads a page restored from the back/forward cache', () => {
    const reload = vi.fn();
    reloadWhenRestoredFromHistory({ reload });

    showPage(true);

    expect(reload).toHaveBeenCalledTimes(1);
    expect(document.documentElement.hidden).toBe(true);
  });

  it('leaves an ordinary load alone', () => {
    const reload = vi.fn();
    reloadWhenRestoredFromHistory({ reload });

    showPage(false);

    expect(reload).not.toHaveBeenCalled();
    expect(document.documentElement.hidden).toBe(false);
  });
});
