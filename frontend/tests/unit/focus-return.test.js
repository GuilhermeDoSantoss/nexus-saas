/**
 * Para onde vai o foco quando um diálogo fecha (src/shared/components/focus-return.js).
 *
 * O jsdom recusa o foco a um controle desabilitado e a mais nada que um navegador recuse, então o
 * controle escondido é provado em um navegador real (tests/e2e/pages/project.spec.js, "leaves the
 * focus on the page when the button that asked is gone").
 */
import { afterEach, describe, expect, it } from 'vitest';
import { returnFocus } from '../../src/shared/components/focus-return.js';

/** Uma página com o conteúdo principal e um botão nele. */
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
