/**
 * A list read from the API one page at a time, with its four states.
 *
 * Every list of the product behaves the same way, and this is where that behaviour lives, so a
 * screen only says where a page comes from and how one item is drawn:
 *
 *   loading  a skeleton, announced as loading, while the first page is on its way;
 *   content  the items, in a list named for assistive technology, with previous and next when
 *            there is more than one page (pagination.js);
 *   empty    what the screen says about a list with nothing in it;
 *   error    the shared error state, with a retry that starts the list over.
 *
 * Rules that matter when changing this:
 *
 * - The pager (cursor-pager.js) is the only thing that knows the position. A move that fails
 *   leaves the page that was on screen, says so in a toast, and can be asked again.
 * - `refresh` asks again for the page on screen after a change made it stale. When that fails the
 *   items are replaced by the error state: they are known to be out of date, and showing them
 *   would be showing something false.
 * - Redrawing removes the control the person had just used (the button of an item, the retry of
 *   the error state). When the focus was inside the list, it stays there after every redraw: on
 *   the list of items when there is one, otherwise on the region that shows the state. A keyboard
 *   user continues from where they were instead of from the top of the document.
 * - A redraw is never read aloud. Pages draw inside a region that announces what arrives in it
 *   (`aria-live`), which is right for the first content and wrong for a list: after every change,
 *   filter and page move, each entry would be read again. The list opts out of that region
 *   (`aria-live="off"`) and says what matters itself: the loading (a status), a failure (an alert)
 *   and what a move changed (the pagination).
 * - A failure may mean more than this list can know: the organization it reads from was
 *   suspended, or is no longer the person's. The screen is asked first (`onFailure`), and when it
 *   takes the failure over, having replaced what the list was part of, the list draws nothing.
 * - A session that ended is announced by the page (session-recovery.js). A move that finds it
 *   gone adds no toast; a first page or a refresh still draws the error state, which then does not
 *   announce itself a second time (error-state.js) and whose retry is how the person goes on
 *   after signing in again.
 */
import { createCursorPager } from '../api/cursor-pager.js';
import { describeError } from '../api/error-messages.js';
import { isAnnouncedSessionLoss } from '../api/problem.js';
import { isCancellation } from '../utils/cancellation.js';
import { el, render } from '../utils/dom.js';
import { errorState } from './error-state.js';
import { paginationControl } from './pagination.js';
import { showToast } from './toast.js';

/** The placeholder shown while the first page loads. */
function skeleton(loadingLabel) {
  return el(
    'div',
    { className: 'placeholder-glow nx-stack nx-stack--sm', attrs: { role: 'status' } },
    [
      el('span', { className: 'visually-hidden', text: loadingLabel }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--short',
        attrs: { 'aria-hidden': 'true' },
      }),
      el('span', {
        className: 'placeholder nx-skeleton nx-skeleton--text',
        attrs: { 'aria-hidden': 'true' },
      }),
    ],
  );
}

/**
 * Creates a paginated list.
 *
 * @template T
 * @param {object} options
 * @param {string} options.label accessible name of the list ("Membros ativos"); also names its
 *   pagination
 * @param {string} options.loadingLabel what is announced while the first page loads
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) => Promise<unknown>} options.loadPage
 *   requests one page; must pass `signal` to the request
 * @param {(item: T) => HTMLElement} options.renderItem draws one item as an `<li>`
 * @param {() => HTMLElement} options.renderEmpty draws the empty state
 * @param {(error: unknown) => boolean} [options.onFailure] called with every read that failed,
 *   before the list reports it; answers true when the screen took the failure over and replaced
 *   what the list was part of, and the list then draws nothing
 * @param {number} [options.limit] items per page; defaults to the pager's
 * @param {string} [options.className] classes of the `<ul>`
 * @returns {{
 *   element: HTMLElement,
 *   open: () => Promise<void>,
 *   refresh: () => Promise<void>,
 *   cancel: () => void,
 * }} `open` starts the list at its first page, showing the skeleton; `refresh` asks again for
 *   the page on screen; `cancel` drops whatever is in flight. None of them throws: every outcome
 *   is drawn
 */
export function pagedList({
  label,
  loadingLabel,
  loadPage,
  renderItem,
  renderEmpty,
  onFailure,
  limit,
  className = '',
}) {
  const pager = createCursorPager(limit === undefined ? { loadPage } : { loadPage, limit });
  const list = el('ul', { className, attrs: { tabindex: '-1', 'aria-label': label } });
  // Able to receive focus by script only: where the focus rests when a redraw removed the
  // control that held it and there is no list of items to take it.
  const region = el('div', { className: 'nx-paged-list__region', attrs: { tabindex: '-1' } });
  const control = paginationControl({
    label: `Páginas: ${label}`,
    onPrevious: () => move(pager.previous()),
    onNext: () => move(pager.next()),
    list,
  });
  // Out of the live region of the page: see the note on redraws at the top of this module.
  const element = el('div', { className: 'nx-paged-list', attrs: { 'aria-live': 'off' } }, [
    region,
    control.element,
  ]);

  /**
   * Changes what the region shows and keeps the focus inside it when it was there.
   *
   * @param {() => void} change replaces the content of the region
   * @param {HTMLElement} [resting] what takes the focus when the change removed the control that
   *   held it
   */
  function redraw(change, resting = region) {
    const heldFocus = region.contains(document.activeElement);
    change();
    if (heldFocus && !region.contains(document.activeElement)) {
      resting.focus();
    }
  }

  /**
   * Draws a page that arrived.
   *
   * @param {import('../api/cursor-pager.js').Page<T>} page
   */
  function draw(page) {
    if (page.items.length === 0) {
      redraw(() => render(region, renderEmpty()));
    } else {
      redraw(() => {
        render(list, ...page.items.map(renderItem));
        render(region, list);
      }, list);
    }
    region.removeAttribute('aria-busy');
    control.update(page);
    if (page.restarted) {
      showToast({
        title: 'A lista voltou para a primeira página',
        message: 'A posição em que você estava deixou de valer.',
      });
    }
  }

  /** Replaces the list with the error state; trying again starts it over. */
  function fail(error) {
    if (isCancellation(error)) {
      return;
    }
    region.removeAttribute('aria-busy');
    if (onFailure?.(error)) {
      return;
    }
    control.update({ pageNumber: 1, hasPrevious: false, hasNext: false });
    redraw(() => render(region, errorState(error, { headingLevel: 3, onRetry: () => open() })));
  }

  /** Follows a move of the pagination; a move that fails leaves the page that was on screen. */
  async function move(moving) {
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await moving);
    } catch (error) {
      if (isCancellation(error)) {
        return;
      }
      region.removeAttribute('aria-busy');
      control.setBusy(false);
      if (onFailure?.(error)) {
        return;
      }
      if (!isAnnouncedSessionLoss(error)) {
        const { title, message } = describeError(error);
        showToast({ variant: 'danger', title, message });
      }
    }
  }

  async function open() {
    redraw(() => render(region, skeleton(loadingLabel)));
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await pager.first());
    } catch (error) {
      fail(error);
    }
  }

  async function refresh() {
    region.setAttribute('aria-busy', 'true');
    try {
      draw(await pager.reload());
    } catch (error) {
      fail(error);
    }
  }

  return { element, open, refresh, cancel: () => pager.cancel() };
}
