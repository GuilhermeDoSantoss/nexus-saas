/**
 * The hold of Tab while a modal opens (src/shared/components/modal-opening.js).
 *
 * What is proven here is the rule itself: which key is held, from when to when, and that nothing
 * is left behind. That a real browser keeps the focus out of the page during a real opening
 * transition is proven in tests/e2e/pages/keyboard.spec.js; jsdom has no transitions, so a
 * dialog there is shown in the same task in which it is opened.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { holdTabWhileOpening } from '../../src/shared/components/modal-opening.js';

/** Presses a key on the document and says whether its default action was prevented. */
function pressed(key, init = {}) {
  const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
  document.body.dispatchEvent(event);
  return event.defaultPrevented;
}

/** The stand-ins created by a test, so that none of their holds outlives it. */
const modals = [];

/** A stand-in for the element of a modal: the hold only listens to its events. */
function modalElement() {
  const element = document.createElement('div');
  document.body.append(element);
  modals.push(element);
  return element;
}

afterEach(() => {
  // The hold lives on the document, which the tests share: each one ends as a modal does.
  for (const modal of modals.splice(0)) {
    modal.dispatchEvent(new Event('hidden.bs.modal'));
  }
  document.body.replaceChildren();
});

describe('holdTabWhileOpening', () => {
  it('holds Tab, forwards and backwards, until the modal is shown', () => {
    const modal = modalElement();

    holdTabWhileOpening(modal);

    expect(pressed('Tab')).toBe(true);
    expect(pressed('Tab', { shiftKey: true })).toBe(true);

    modal.dispatchEvent(new Event('shown.bs.modal'));

    expect(pressed('Tab')).toBe(false);
    expect(pressed('Tab', { shiftKey: true })).toBe(false);
  });

  it('holds nothing but Tab', () => {
    holdTabWhileOpening(modalElement());

    for (const key of ['Enter', ' ', 'Escape', 'ArrowDown', 'a', 'F5']) {
      expect(pressed(key), key).toBe(false);
    }
    expect(pressed('r', { ctrlKey: true })).toBe(false);
  });

  it('lets go when the modal is gone without ever having been shown', () => {
    const modal = modalElement();
    holdTabWhileOpening(modal);

    modal.dispatchEvent(new Event('hidden.bs.modal'));

    expect(pressed('Tab')).toBe(false);
  });

  it('holds before any handler of the page sees the key', () => {
    const seen = [];
    const control = document.createElement('button');
    document.body.append(control);
    control.addEventListener('keydown', (event) => seen.push(event.defaultPrevented));
    holdTabWhileOpening(modalElement());

    control.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true }),
    );

    expect(seen).toEqual([true]);
  });

  it('keeps holding for a modal that is still opening when another one is shown', () => {
    const first = modalElement();
    const second = modalElement();
    holdTabWhileOpening(first);
    holdTabWhileOpening(second);

    first.dispatchEvent(new Event('shown.bs.modal'));
    expect(pressed('Tab')).toBe(true);

    second.dispatchEvent(new Event('shown.bs.modal'));
    expect(pressed('Tab')).toBe(false);
  });
});
