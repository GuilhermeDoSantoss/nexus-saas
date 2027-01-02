/**
 * A retenção do Tab enquanto um modal abre (src/shared/components/modal-opening.js).
 *
 * O que se prova aqui é a própria regra: que tecla é retida, de quando até quando, e que nada fica
 * para trás. Que um navegador real mantém o foco fora da página durante uma transição de abertura
 * real é provado em tests/e2e/pages/keyboard.spec.js; o jsdom não tem transições, então um diálogo
 * ali é mostrado na mesma tarefa em que é aberto.
 */
import { afterEach, describe, expect, it } from 'vitest';
import { holdTabWhileOpening } from '../../src/shared/components/modal-opening.js';

/** Aperta uma tecla no documento e diz se a ação padrão dela foi impedida. */
function pressed(key, init = {}) {
  const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
  document.body.dispatchEvent(event);
  return event.defaultPrevented;
}

/**
 * Os substitutos criados por um teste, para que nenhuma das retenções deles viva mais do que ele.
 */
const modals = [];

/** Um substituto do elemento de um modal: a retenção só ouve os eventos dele. */
function modalElement() {
  const element = document.createElement('div');
  document.body.append(element);
  modals.push(element);
  return element;
}

afterEach(() => {
  // A retenção vive no documento, que os testes compartilham: cada uma termina como termina um
  // modal.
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
