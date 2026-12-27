/** Cursor pagination as the interface uses it (docs/api/PAGINATION.md). */
import { describe, expect, it, vi } from 'vitest';
import { DEFAULT_PAGE_SIZE, createCursorPager } from '../../src/shared/api/cursor-pager.js';
import { ApiError, UNEXPECTED_RESPONSE_CODE } from '../../src/shared/api/problem.js';
import { isCancellation } from '../../src/shared/utils/cancellation.js';

/**
 * A list of the API over `items`, paginated like the backend does: the cursor is opaque for the
 * client, and here simply names the index of the first item of the page.
 */
function listOf(items) {
  return vi.fn(async ({ cursor, limit }) => {
    const start = cursor === null ? 0 : Number(cursor.replace('after:', ''));
    const end = start + limit;
    return {
      items: items.slice(start, end),
      nextCursor: end < items.length ? `after:${end}` : null,
    };
  });
}

const invalidCursor = (code = 'project.invalid_cursor') => new ApiError({ status: 400, code });

describe('createCursorPager', () => {
  it('asks for the first page without a cursor and with the page size', async () => {
    const loadPage = listOf(['a', 'b', 'c']);
    const pager = createCursorPager({ loadPage, limit: 2 });

    const page = await pager.first();

    expect(loadPage).toHaveBeenCalledWith({
      cursor: null,
      limit: 2,
      signal: expect.any(AbortSignal),
    });
    expect(page).toEqual({
      items: ['a', 'b'],
      pageNumber: 1,
      hasPrevious: false,
      hasNext: true,
      restarted: false,
    });
  });

  it('uses the default page size when the screen does not choose', async () => {
    const loadPage = listOf([]);

    await createCursorPager({ loadPage }).first();

    expect(loadPage.mock.calls[0][0].limit).toBe(DEFAULT_PAGE_SIZE);
  });

  it.each([0, 101, 2.5, '25', Number.NaN])('refuses the page size %j', (limit) => {
    expect(() => createCursorPager({ loadPage: listOf([]), limit })).toThrow(RangeError);
  });

  it('sends the cursor of the previous answer, untouched, to get the next page', async () => {
    const loadPage = listOf(['a', 'b', 'c', 'd', 'e']);
    const pager = createCursorPager({ loadPage, limit: 2 });

    await pager.first();
    const second = await pager.next();
    const third = await pager.next();

    expect(loadPage.mock.calls.map(([page]) => page.cursor)).toEqual([null, 'after:2', 'after:4']);
    expect(second).toMatchObject({
      items: ['c', 'd'],
      pageNumber: 2,
      hasPrevious: true,
      hasNext: true,
    });
    expect(third).toMatchObject({ items: ['e'], pageNumber: 3, hasPrevious: true, hasNext: false });
  });

  it('goes back through the cursors of the pages already visited', async () => {
    const loadPage = listOf(['a', 'b', 'c', 'd', 'e']);
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();
    await pager.next();
    await pager.next();

    const second = await pager.previous();
    const first = await pager.previous();

    expect(second).toMatchObject({ items: ['c', 'd'], pageNumber: 2, hasPrevious: true });
    expect(first).toMatchObject({ items: ['a', 'b'], pageNumber: 1, hasPrevious: false });
    expect(loadPage.mock.calls.slice(3).map(([page]) => page.cursor)).toEqual(['after:2', null]);
  });

  it('moves forward again from a page it went back to, with the cursor of the newer answer', async () => {
    const loadPage = listOf(['a', 'b', 'c', 'd', 'e']);
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();
    await pager.next();
    await pager.previous();

    const second = await pager.next();

    expect(second).toMatchObject({ items: ['c', 'd'], pageNumber: 2 });
  });

  it('refuses a move the list does not offer', async () => {
    const pager = createCursorPager({ loadPage: listOf(['a']), limit: 2 });
    await pager.first();

    await expect(pager.next()).rejects.toThrow(RangeError);
    await expect(pager.previous()).rejects.toThrow(RangeError);
  });

  it('starts over from the first page with first()', async () => {
    const loadPage = listOf(['a', 'b', 'c']);
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();
    await pager.next();

    const page = await pager.first();

    expect(page).toMatchObject({ items: ['a', 'b'], pageNumber: 1, hasPrevious: false });
    await expect(pager.previous()).rejects.toThrow(RangeError);
  });
});

describe('a cursor the API refuses', () => {
  it.each([
    'project.invalid_cursor',
    'task.invalid_cursor',
    'invitation.invalid_cursor',
    'audit.invalid_cursor',
    'organization.invalid_member_cursor',
  ])('is discarded and the first page requested once (%s)', async (code) => {
    const loadPage = vi
      .fn()
      .mockResolvedValueOnce({ items: ['a', 'b'], nextCursor: 'stale' })
      .mockRejectedValueOnce(invalidCursor(code))
      .mockResolvedValueOnce({ items: ['a', 'b'], nextCursor: 'fresh' });
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();

    const page = await pager.next();

    expect(page).toEqual({
      items: ['a', 'b'],
      pageNumber: 1,
      hasPrevious: false,
      hasNext: true,
      restarted: true,
    });
    expect(loadPage.mock.calls.map(([asked]) => asked.cursor)).toEqual([null, 'stale', null]);
  });

  it('is not retried when it is the first page that fails', async () => {
    const failure = invalidCursor();
    const loadPage = vi.fn().mockRejectedValue(failure);

    await expect(createCursorPager({ loadPage }).first()).rejects.toBe(failure);
    expect(loadPage).toHaveBeenCalledTimes(1);
  });

  it('reports the failure of the first page requested in its place', async () => {
    const unavailable = new ApiError({ status: 503, code: 'platform.dependency_unavailable' });
    const loadPage = vi
      .fn()
      .mockResolvedValueOnce({ items: ['a'], nextCursor: 'stale' })
      .mockRejectedValueOnce(invalidCursor())
      .mockRejectedValueOnce(unavailable);
    const pager = createCursorPager({ loadPage, limit: 1 });
    await pager.first();

    await expect(pager.next()).rejects.toBe(unavailable);
  });

  it.each([
    ['another refusal of the request', new ApiError({ status: 400, code: 'task.invalid_filter' })],
    [
      'a cursor code with another status',
      new ApiError({ status: 409, code: 'project.invalid_cursor' }),
    ],
    [
      'a missing permission',
      new ApiError({ status: 403, code: 'authorization.permission_denied' }),
    ],
  ])('is not confused with %s', async (_case, failure) => {
    const loadPage = vi
      .fn()
      .mockResolvedValueOnce({ items: ['a'], nextCursor: 'c1' })
      .mockRejectedValueOnce(failure);
    const pager = createCursorPager({ loadPage, limit: 1 });
    await pager.first();

    await expect(pager.next()).rejects.toBe(failure);
    expect(loadPage).toHaveBeenCalledTimes(2);
  });
});

describe('a move that fails or is replaced', () => {
  it('leaves the position where it was', async () => {
    const loadPage = vi
      .fn()
      .mockResolvedValueOnce({ items: ['a'], nextCursor: 'c1' })
      .mockRejectedValueOnce(new ApiError({ status: 503, code: 'platform.dependency_unavailable' }))
      .mockResolvedValueOnce({ items: ['b'], nextCursor: null });
    const pager = createCursorPager({ loadPage, limit: 1 });
    await pager.first();

    await expect(pager.next()).rejects.toMatchObject({ status: 503 });
    const page = await pager.next();

    expect(page).toMatchObject({ items: ['b'], pageNumber: 2, hasNext: false });
    expect(loadPage.mock.calls[2][0].cursor).toBe('c1');
  });

  it('cancels the page still loading when another move is made, and never delivers it', async () => {
    let releaseSlow;
    const signals = [];
    const loadPage = vi.fn(({ cursor, signal }) => {
      signals.push(signal);
      if (cursor === null && signals.length === 1) {
        return new Promise((resolve) => {
          releaseSlow = () => resolve({ items: ['stale'], nextCursor: null });
        });
      }
      return Promise.resolve({ items: ['fresh'], nextCursor: null });
    });
    const pager = createCursorPager({ loadPage });

    const slow = pager.first();
    const fast = pager.first();
    releaseSlow();

    await expect(fast).resolves.toMatchObject({ items: ['fresh'] });
    await expect(slow).rejects.toSatisfy(isCancellation);
    expect(signals[0].aborted).toBe(true);
  });

  it('can be cancelled without another move', async () => {
    const loadPage = vi.fn(() => new Promise(() => {}));
    const pager = createCursorPager({ loadPage });

    const pending = pager.first();
    pager.cancel();

    await expect(pending).rejects.toSatisfy(isCancellation);
  });
});

describe('reload', () => {
  it('asks again for the page on screen', async () => {
    const loadPage = listOf(['a', 'b', 'c', 'd']);
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();
    await pager.next();

    const page = await pager.reload();

    expect(page).toMatchObject({ items: ['c', 'd'], pageNumber: 2 });
    expect(loadPage.mock.calls.at(-1)[0].cursor).toBe('after:2');
  });

  it('shows the page before when the change emptied the last page', async () => {
    const items = ['a', 'b', 'c'];
    const loadPage = vi.fn(async ({ cursor, limit }) => {
      const start = cursor === null ? 0 : Number(cursor.replace('after:', ''));
      const end = start + limit;
      return {
        items: items.slice(start, end),
        nextCursor: end < items.length ? `after:${end}` : null,
      };
    });
    const pager = createCursorPager({ loadPage, limit: 2 });
    await pager.first();
    await pager.next();
    // The only item of the last page is removed, and the screen reloads the list.
    items.pop();

    const page = await pager.reload();

    expect(page).toMatchObject({
      items: ['a', 'b'],
      pageNumber: 1,
      hasPrevious: false,
      hasNext: false,
    });
  });

  it('keeps an empty first page as it is: the list is empty', async () => {
    const pager = createCursorPager({ loadPage: listOf([]) });
    await pager.first();

    await expect(pager.reload()).resolves.toMatchObject({ items: [], pageNumber: 1 });
  });
});

describe('an answer that is not a page', () => {
  it.each([
    ['no item list', { nextCursor: null }],
    ['items that are not a list', { items: 'a,b', nextCursor: null }],
    ['no cursor member', { items: [] }],
    ['a cursor that is not text', { items: [], nextCursor: 42 }],
    ['an empty cursor', { items: [], nextCursor: '' }],
    ['no body', null],
  ])('is a failure, not an empty list: %s', async (_case, answer) => {
    const pager = createCursorPager({ loadPage: vi.fn().mockResolvedValue(answer) });

    await expect(pager.first()).rejects.toMatchObject({ code: UNEXPECTED_RESPONSE_CODE });
  });
});
