/**
 * Uma página com dados da sessão é carregada de novo quando o navegador a restaura do histórico.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { reloadWhenRestoredFromHistory } from '../../src/shared/utils/page-restore.js';

/**
 * Dispara `pageshow` como faz um navegador.
 *
 * @param {boolean} persisted true para uma página restaurada do cache de histórico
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
