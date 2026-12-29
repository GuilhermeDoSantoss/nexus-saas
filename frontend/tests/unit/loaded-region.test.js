/**
 * The region that reads its own data: what every one of them gets right, whatever it draws.
 *
 * The cards that use it (plan-usage.test.js, work-summary.test.js, recent-activity.test.js) test
 * what they write; the life of the region is tested once, here.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../src/shared/api/problem.js';
import { createLoadedRegion } from '../../src/shared/components/loaded-region.js';
import { el } from '../../src/shared/utils/dom.js';

let page;
let read;
let region;

/** Opens a region that writes `value` in a button, so there is something to focus. */
function open(options = {}) {
  region = createLoadedRegion({
    className: 'nx-example',
    loadingLabel: 'Carregando o exemplo',
    unavailableText: 'O exemplo não pôde ser lido agora.',
    read,
    accepts: (answer) => typeof answer?.value === 'string',
    draw: ({ value }) => [el('button', { text: value, attrs: { type: 'button' } })],
    page,
    ...options,
  });
  document.body.append(region.element);
  region.open();
}

const drawn = (text) => vi.waitFor(() => expect(region.element.textContent).toBe(text));
const failed = () =>
  vi.waitFor(() => expect(region.element.querySelector('.nx-error-state')).not.toBeNull());
const retry = () =>
  [...region.element.querySelectorAll('button')].find(
    (button) => button.textContent === 'Tentar novamente',
  );

const unavailable = () =>
  new ApiError({ status: 503, code: 'platform.dependency_unavailable', message: 'down' });

beforeEach(() => {
  page = { leavesPage: vi.fn(() => false) };
  read = vi.fn().mockResolvedValue({ value: 'primeiro' });
});

afterEach(() => {
  document.body.replaceChildren();
});

describe('createLoadedRegion', () => {
  it('says that it is loading until the answer is drawn', async () => {
    open();

    expect(region.element.querySelector('[role="status"]').textContent).toBe(
      'Carregando o exemplo',
    );
    await drawn('primeiro');
    expect(region.element.className).toBe('nx-loaded-region nx-example');
  });

  it('is not read aloud again by the page that announces its content', () => {
    open();

    expect(region.element.getAttribute('aria-live')).toBe('off');
  });

  it('refuses an answer without what it needs, instead of drawing it', async () => {
    read.mockResolvedValue({});
    open();

    await failed();

    expect(region.element.textContent).not.toMatch(/undefined|null/);
  });

  it('tries again only what failed, from the skeleton, and draws the new answer', async () => {
    read.mockRejectedValueOnce(unavailable());
    open();
    await failed();

    retry().click();

    expect(region.element.querySelector('[role="status"]')).not.toBeNull();
    await drawn('primeiro');
    expect(read).toHaveBeenCalledTimes(2);
  });

  it('keeps what is on screen while it reads again', async () => {
    open();
    await drawn('primeiro');
    read.mockResolvedValue({ value: 'segundo' });

    region.refresh();

    expect(region.element.textContent).toBe('primeiro');
    await drawn('segundo');
  });

  it('draws only the newest of two reads, even when the older one answers last', async () => {
    let answerOld;
    read.mockReturnValueOnce(
      new Promise((resolve) => {
        answerOld = resolve;
      }),
    );
    open();
    read.mockResolvedValue({ value: 'novo' });
    region.refresh();
    await drawn('novo');

    answerOld({ value: 'antigo' });
    await Promise.resolve();

    expect(region.element.textContent).toBe('novo');
  });

  it('shows the data a change brought, and nothing of a read that was on its way', async () => {
    let answerOld;
    read.mockReturnValueOnce(
      new Promise((resolve) => {
        answerOld = resolve;
      }),
    );
    open();

    region.show({ value: 'alterado' });
    answerOld({ value: 'antigo' });
    // A whole task, so that whatever would be drawn of the old answer had the time to be.
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(region.element.textContent).toBe('alterado');
    expect(read).toHaveBeenCalledTimes(1);
  });

  it('aborts and draws nothing of a read that was cancelled', async () => {
    let signal;
    read.mockImplementation((given) => {
      signal = given;
      return new Promise((_, reject) => {
        given.addEventListener('abort', () => reject(given.reason));
      });
    });
    open();
    const loading = region.element.innerHTML;

    region.cancel();
    // A whole task, so that whatever would be drawn of the refusal had the time to be.
    await new Promise((resolve) => setTimeout(resolve, 0));

    expect(signal.aborted).toBe(true);
    expect(region.element.innerHTML).toBe(loading);
    expect(page.leavesPage).not.toHaveBeenCalled();
  });

  it('hands to the page the refusal that is about the whole page, and draws nothing', async () => {
    const refusal = new ApiError({ status: 403, code: 'tenant.suspended', message: 'refused' });
    page.leavesPage.mockReturnValue(true);
    read.mockRejectedValue(refusal);
    open();

    await vi.waitFor(() => expect(page.leavesPage).toHaveBeenCalledWith(refusal));

    expect(region.element.querySelector('.nx-error-state')).toBeNull();
  });

  it('does not announce again a session that ended, and reads again when the person is back', async () => {
    const lost = new ApiError({ status: 401, code: 'authentication.required' });
    lost.sessionLossAnnounced = true;
    read.mockRejectedValueOnce(lost);
    open();
    await vi.waitFor(() => expect(retry()).toBeDefined());

    expect(region.element.textContent).toBe('O exemplo não pôde ser lido agora.Tentar novamente');
    expect(region.element.querySelector('[role="alert"]')).toBeNull();

    // The person signed in in another tab and came back to this one.
    retry().click();

    await drawn('primeiro');
    expect(read).toHaveBeenCalledTimes(2);
  });

  it('keeps the keyboard focus when the redraw removes the control that held it', async () => {
    read.mockRejectedValueOnce(unavailable());
    open();
    await failed();

    retry().focus();
    retry().click();

    expect(document.activeElement).toBe(region.element);
    await drawn('primeiro');
    expect(document.activeElement).toBe(region.element);
  });

  it('does not take the focus from another part of the page', async () => {
    const elsewhere = el('button', { text: 'fora' });
    document.body.append(elsewhere);
    elsewhere.focus();

    open();
    await drawn('primeiro');

    expect(document.activeElement).toBe(elsewhere);
  });

  it('puts the loading and the failure inside the frame of the caller', async () => {
    read.mockRejectedValue(unavailable());
    open({ frame: (state) => [el('h2', { text: 'Título' }), state] });

    expect(region.element.firstElementChild.textContent).toBe('Título');
    await failed();
    expect(region.element.firstElementChild.textContent).toBe('Título');
  });
});
