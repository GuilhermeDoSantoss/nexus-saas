/**
 * A region of a page that reads its own data: the usage of the plan, the indicators of an
 * organization, its recent activity.
 *
 * A page made of independent reads must not wait for the slowest one, nor lose everything when
 * one of them fails. Each region therefore has its own life, the same for all of them:
 *
 *   loading   a skeleton and a sentence for a screen reader;
 *   content   what the caller draws from the answer;
 *   error     the shared error state, with a way to try again that reads only this region.
 *
 * What every region must get right, and is written only here:
 *
 * - A newer read replaces one that is on its way, so an old answer is never drawn over a new one.
 * - A failure that is news about the whole page (the organization was suspended, or is no longer
 *   the person's) is handed to the page, which replaces all of its regions at once
 *   (organization-page-host.js). A session that ended is announced by the page as a whole: the
 *   region only says that it could not be read, and keeps the way to read it again, because the
 *   person signs in in another tab and comes back to this one.
 * - An answer without what the region needs is a failure, never a region with "undefined" in it:
 *   the caller's `accepts` decides.
 * - A redraw keeps the keyboard focus in the region when it was there: the control that held it
 *   ("Tentar novamente") leaves with what is replaced, and the focus would fall to the document.
 * - It is out of the region of the page that announces its content (`aria-live`), because it is
 *   drawn again after every change and a screen reader would read all of it each time.
 */
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { createLatestOnly, isCancellation } from '../utils/cancellation.js';
import { el, render } from '../utils/dom.js';
import { errorState, retryButton } from './error-state.js';

/**
 * @template [T=unknown]
 * @typedef {object} LoadedRegion
 * @property {HTMLElement} element the region, to be placed in the page
 * @property {() => void} open shows the skeleton and reads for the first time
 * @property {() => void} refresh reads again, keeping what is on screen until the answer arrives
 * @property {(data: T) => void} show draws data that a change of this page brought, without
 *   asking for them; a read on its way is dropped, because it may bring something older
 * @property {() => void} cancel drops what is in flight
 */

/**
 * Creates a region.
 *
 * @template T
 * @param {object} options
 * @param {string} [options.className] classes of the region
 * @param {string} options.loadingLabel what a screen reader is told while the region loads
 * @param {string} options.unavailableText what the region says when the session ended before it
 *   could be read, next to the button that reads it again
 * @param {(signal: AbortSignal) => Promise<unknown>} options.read asks for the data
 * @param {(answer: unknown) => boolean} options.accepts whether the answer has everything
 *   `draw` writes
 * @param {(data: T) => Array<Node | null | false>} options.draw the content, from an accepted
 *   answer
 * @param {(state: Node) => Node[]} [options.frame] what surrounds the skeleton and the failure,
 *   for a region whose heading or card is part of what `draw` returns; by default nothing does
 * @param {import('./organization-page-host.js').OrganizationPageHost} options.page the page the
 *   region belongs to
 * @returns {LoadedRegion<T>}
 */
export function createLoadedRegion({
  className = '',
  loadingLabel,
  unavailableText,
  read,
  accepts,
  draw,
  frame = (state) => [state],
  page,
}) {
  // Able to receive focus by script only: where the focus rests when a redraw removes the
  // control that held it.
  const element = el('div', {
    className: ['nx-loaded-region', className].filter(Boolean).join(' '),
    attrs: { tabindex: '-1', 'aria-live': 'off' },
  });
  const latest = createLatestOnly();

  /**
   * Replaces the content of the region and keeps the focus in it when it was there.
   *
   * @param {Array<Node | null | false>} nodes the new content
   */
  function replace(nodes) {
    const heldFocus = element.contains(document.activeElement);
    render(element, ...nodes);
    if (heldFocus && !element.contains(document.activeElement)) {
      element.focus({ preventScroll: true });
    }
  }

  function showLoading() {
    replace(
      frame(
        el(
          'div',
          { className: 'placeholder-glow nx-stack nx-stack--sm', attrs: { role: 'status' } },
          [
            el('span', { className: 'visually-hidden', text: loadingLabel }),
            el('span', {
              className: 'placeholder nx-skeleton nx-skeleton--short',
              attrs: { 'aria-hidden': 'true' },
            }),
            el('span', {
              className: 'placeholder nx-skeleton nx-skeleton--text',
              attrs: { 'aria-hidden': 'true' },
            }),
          ],
        ),
      ),
    );
  }

  /** Reads again after a failure, from the skeleton: what failed left nothing to keep. */
  function retry() {
    showLoading();
    void load();
  }

  /** Reads and draws; a newer read replaces one that is on its way. */
  async function load() {
    try {
      const answer = await latest.run(read);
      if (!accepts(answer)) {
        throw new TypeError(`Unexpected answer for "${loadingLabel}"`);
      }
      replace(draw(/** @type {T} */ (answer)));
    } catch (error) {
      if (isCancellation(error) || page.leavesPage(error)) {
        return;
      }
      replace(
        frame(
          isAnnouncedSessionLoss(error)
            ? el('div', { className: 'nx-stack nx-stack--sm' }, [
                el('p', { className: 'text-secondary mb-0', text: unavailableText }),
                el('div', {}, [retryButton(retry)]),
              ])
            : errorState(error, { headingLevel: 3, onRetry: retry }),
        ),
      );
    }
  }

  return {
    element,
    open() {
      showLoading();
      void load();
    },
    refresh: () => void load(),
    show(data) {
      latest.cancel();
      replace(draw(data));
    },
    cancel: () => latest.cancel(),
  };
}
