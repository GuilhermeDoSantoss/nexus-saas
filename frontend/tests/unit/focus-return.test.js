/**
 * Where the focus goes when a dialog closes (src/shared/components/focus-return.js).
 *
 * jsdom refuses focus to a disabled control and to nothing else a browser refuses, so the hidden
 * control is proven in a real browser (tests/e2e/pages/project.spec.js, "leaves the focus on the
 * page when the button that asked is gone").
 */
import { afterEach, describe, expect, it } from 'vitest';
import { returnFocus } from '../../src/shared/components/focus-return.js';

/** A page with its main content and one button in it. */
function pageWithButton() {
  const main = document.createElement('main');
  main.tabIndex = -1;
  const button = document.createElement('button');
  main.append(button);
  document.body.append(main);
  return { main, button };
}

afterEach(() => document.body.replaceChildren());

describe('returnFocus', () => {
  it('gives the focus back to the control that opened the dialog', () => {
    const { button } = pageWithButton();

    returnFocus(button);

    expect(document.activeElement).toBe(button);
  });

  it('goes to the main content when the control left the page', () => {
    const { main, button } = pageWithButton();
    button.remove();

    returnFocus(button);

    expect(document.activeElement).toBe(main);
  });

  it('goes to the main content when the control no longer accepts the focus', () => {
    const { main, button } = pageWithButton();
    button.disabled = true;

    returnFocus(button);

    expect(document.activeElement).toBe(main);
  });

  it('goes to the main content when nothing is known to have opened the dialog', () => {
    const { main } = pageWithButton();

    returnFocus(null);

    expect(document.activeElement).toBe(main);
  });

  it('does nothing in a page without main content', () => {
    expect(() => returnFocus(null)).not.toThrow();
    expect(document.activeElement).toBe(document.body);
  });
});
