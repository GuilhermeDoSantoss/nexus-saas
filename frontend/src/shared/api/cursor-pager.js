/**
 * Pages of a list of the API, one at a time.
 *
 * Every list of the browser API is paginated by an opaque cursor (docs/api/PAGINATION.md): a page
 * answers `{ items, nextCursor }`, and `nextCursor` is sent back, untouched, to get the page that
 * follows. There is no page number and no total on the wire. This module keeps the position of
 * one list on screen and offers the three moves a person makes: first page, next and previous.
 *
 * Rules it applies so that no screen has to:
 *
 * - A cursor is never built, edited or kept beyond the list on screen. The cursors of the pages
 *   already visited stay in memory only, which is what makes "previous" possible; nothing is
 *   written to storage or to the address bar.
 * - The API may refuse a cursor it issued (`400` with the list's cursor code): the position no
 *   longer serves. As the contract prescribes, the cursor is discarded and the first page is
 *   requested once, and the page says so (`restarted`), so the screen can tell the person why the
 *   list went back to the beginning.
 * - Only the latest move counts. Asking for another page while one is loading cancels the older
 *   request, whose answer is never delivered.
 *
 * Authorization is not the pager's business: the backend resolves the organization and the
 * permission again on every page.
 */
import { ApiError, UNEXPECTED_RESPONSE_CODE } from './problem.js';
import { createLatestOnly } from '../utils/cancellation.js';

/** Items per page when the screen does not choose; the API accepts 1 to 100 and defaults to 50. */
export const DEFAULT_PAGE_SIZE = 25;

/** The most any list of the API answers in one page (openapi/nexus-api.yaml, `limit`). */
export const LARGEST_PAGE = 100;

/**
 * Codes with which the lists refuse a cursor: `project.invalid_cursor`,
 * `organization.invalid_member_cursor` and the like (docs/api/ERROR_CATALOG.md).
 */
const INVALID_CURSOR_CODE = /\.invalid_(?:[a-z]+_)*cursor$/;

/**
 * @template T
 * @typedef {object} Page
 * @property {T[]} items the items of the page, in the order of the list
 * @property {number} pageNumber position among the pages visited, starting at 1
 * @property {boolean} hasPrevious whether a page comes before this one
 * @property {boolean} hasNext whether the API announced another page
 * @property {boolean} restarted true when the list went back to its first page because the
 *   position asked for was no longer valid
 */

/**
 * Creates the pager of one list.
 *
 * @template T
 * @param {object} options
 * @param {(page: { cursor: string | null, limit: number, signal: AbortSignal }) => Promise<unknown>} options.loadPage
 *   requests one page; `cursor` is null for the first. Must pass `signal` to the request
 * @param {number} [options.limit] items per page, 1 to 100; defaults to {@link DEFAULT_PAGE_SIZE}
 * @returns {{
 *   first: () => Promise<Page<T>>,
 *   next: () => Promise<Page<T>>,
 *   previous: () => Promise<Page<T>>,
 *   reload: () => Promise<Page<T>>,
 *   cancel: () => void,
 * }} every move resolves with the page it reached, throws the `ApiError` of the request, or
 *   throws a cancellation when a later move replaced it. `reload` asks again for the page on
 *   screen, after a change made its content stale
 * @throws {RangeError} when `limit` is outside the range the API accepts
 */
export function createCursorPager({ loadPage, limit = DEFAULT_PAGE_SIZE }) {
  if (!Number.isInteger(limit) || limit < 1 || limit > LARGEST_PAGE) {
    throw new RangeError('A page holds 1 to 100 items');
  }
  const latest = createLatestOnly();
  /** Cursor of each page visited so far; the first page has none. */
  let trail = /** @type {Array<string | null>} */ ([null]);
  /** Index, in `trail`, of the page on screen. */
  let position = 0;
  /** Cursor of the page after the one on screen; null when it is the last. */
  let following = /** @type {string | null} */ (null);

  /**
   * Requests the page at `target` of `visited` and, only when it arrives, makes it the page on
   * screen. A failed or cancelled move leaves the position where it was.
   */
  async function moveTo(visited, target) {
    return latest.run(async (signal) => {
      let reached = target;
      let restarted = false;
      let page;
      try {
        page = await read(visited[target], signal);
      } catch (error) {
        if (target === 0 || !isInvalidCursor(error)) {
          throw error;
        }
        reached = 0;
        restarted = true;
        page = await read(null, signal);
      }
      // A move replaced while its answer was being read must not change the position.
      signal.throwIfAborted();
      trail = visited.slice(0, reached + 1);
      position = reached;
      following = page.nextCursor;
      return {
        items: page.items,
        pageNumber: position + 1,
        hasPrevious: position > 0,
        hasNext: following !== null,
        restarted,
      };
    });
  }

  /** Requests one page and checks that it is the document the contract promises. */
  async function read(cursor, signal) {
    const page = /** @type {{ items?: unknown, nextCursor?: unknown }} */ (
      await loadPage({ cursor, limit, signal })
    );
    const cursorIsValid = page?.nextCursor === null || typeof page?.nextCursor === 'string';
    if (!Array.isArray(page?.items) || !cursorIsValid || page.nextCursor === '') {
      throw new ApiError({ status: 200, code: UNEXPECTED_RESPONSE_CODE });
    }
    return /** @type {{ items: T[], nextCursor: string | null }} */ (page);
  }

  return {
    first: () => moveTo([null], 0),
    next() {
      if (following === null) {
        return Promise.reject(new RangeError('The list has no next page'));
      }
      return moveTo([...trail, following], position + 1);
    },
    previous() {
      if (position === 0) {
        return Promise.reject(new RangeError('The list has no previous page'));
      }
      return moveTo(trail, position - 1);
    },
    async reload() {
      const page = await moveTo(trail, position);
      // The change that asked for the reload may have emptied the last page (its only item was
      // removed): an empty page with others before it is shown as the page before.
      return page.items.length === 0 && page.hasPrevious ? moveTo(trail, position - 1) : page;
    },
    cancel: () => latest.cancel(),
  };
}

/**
 * Whether an error is the API refusing a cursor.
 *
 * @param {unknown} error what the page request threw
 * @returns {boolean} true for a `400` whose code is a list's cursor code
 */
function isInvalidCursor(error) {
  return error instanceof ApiError && error.status === 400 && INVALID_CURSOR_CODE.test(error.code);
}
