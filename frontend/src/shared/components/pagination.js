/**
 * Previous and next of a paginated list.
 *
 * The lists of the API are paginated by cursor (docs/api/PAGINATION.md): there is a next page or
 * there is not, and no total. The control therefore offers two moves and says which page is on
 * screen; it never shows page numbers to jump to, which the API could not serve.
 *
 * - Two real buttons inside a labelled `nav`: they act on the page, they do not navigate.
 * - A move that does not exist is a disabled button, not a hidden one, so the control keeps its
 *   shape while the person pages through.
 * - While a page loads both buttons are disabled and the one that was pressed shows it is
 *   working: a second click cannot ask for the page after the one still loading.
 * - The page on screen is announced when it changes (`role="status"`), which is how a screen
 *   reader user learns that the list below was replaced.
 * - Focus is kept: when the pressed button becomes disabled (the last page was reached), focus
 *   goes to the other button instead of being dropped to the top of the document.
 * - A list that fits in one page shows no control at all. When the control disappears while it
 *   holds the focus (the list shrank to one page), focus goes to the list it was paging.
 *
 * The control holds no data and decides nothing: the pager (cursor-pager.js) knows the position,
 * and the screen draws the items.
 */
import { ChevronLeft, ChevronRight } from 'lucide';
import { el } from '../utils/dom.js';
import { setButtonBusy } from './busy-button.js';
import { icon } from './icon.js';

/**
 * Creates the control of one list.
 *
 * @param {object} options
 * @param {string} options.label accessible name of the navigation, naming the list
 *   ("Páginas da lista de projetos")
 * @param {() => void} options.onPrevious asked when the person wants the page before
 * @param {() => void} options.onNext asked when the person wants the page after
 * @param {HTMLElement} [options.list] the list this control pages through, able to receive focus
 *   (`tabindex="-1"`): where focus goes when the control disappears while holding it
 * @returns {{
 *   element: HTMLElement,
 *   update: (page: { pageNumber: number, hasPrevious: boolean, hasNext: boolean }) => void,
 *   setBusy: (busy: boolean) => void,
 * }} `update` shows the position of a page that arrived and ends the busy state; `setBusy(false)`
 *   ends it after a move that failed, leaving the position as it was
 */
export function paginationControl({ label, onPrevious, onNext, list }) {
  const previous = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      icon(ChevronLeft),
      el('span', { text: 'Anterior' }),
    ])
  );
  const next = /** @type {HTMLButtonElement} */ (
    el('button', { className: 'btn btn-secondary', attrs: { type: 'button' } }, [
      el('span', { text: 'Próxima' }),
      icon(ChevronRight),
    ])
  );
  const status = el('p', { className: 'nx-pagination__status', attrs: { role: 'status' } });
  const element = el('nav', { className: 'nx-pagination', attrs: { 'aria-label': label } }, [
    status,
    el('div', { className: 'nx-pagination__actions' }, [previous, next]),
  ]);
  element.hidden = true;

  /** What the last page that arrived allows; restored when a move fails. */
  let available = { hasPrevious: false, hasNext: false };
  /** The button whose move is in flight, so focus can be kept where the person was. */
  let pressed = /** @type {HTMLButtonElement | null} */ (null);

  /** Starts a move: both directions are blocked until the page arrives or the move fails. */
  function start(button, move) {
    pressed = button;
    setButtonBusy(button, true);
    previous.disabled = true;
    next.disabled = true;
    move();
  }

  /**
   * Ends the busy state and gives focus back to a button that can receive it.
   *
   * Focus is only restored when it is still where the move left it: on the pressed button, or
   * nowhere, which is where some browsers put it when the focused button is disabled. A person
   * who went on to another control while the page loaded keeps the focus there.
   */
  function settle() {
    setButtonBusy(previous, false);
    setButtonBusy(next, false);
    previous.disabled = !available.hasPrevious;
    next.disabled = !available.hasNext;
    if (pressed) {
      const focused = document.activeElement;
      if (focused === pressed || focused === document.body || focused === null) {
        const target = [pressed, pressed === next ? previous : next].find(
          (button) => !button.disabled,
        );
        target?.focus();
      }
      pressed = null;
    }
  }

  previous.addEventListener('click', () => start(previous, onPrevious));
  next.addEventListener('click', () => start(next, onNext));

  return {
    element,
    update({ pageNumber, hasPrevious, hasNext }) {
      available = { hasPrevious, hasNext };
      const gone = !hasPrevious && !hasNext;
      // Asked before the control is hidden: a hidden element cannot hold the focus, and a browser
      // may already have dropped it when the pressed button was disabled.
      const focused = document.activeElement;
      const heldFocus =
        element.contains(focused) ||
        (pressed !== null && (focused === document.body || focused === null));
      element.hidden = gone;
      status.textContent = `Página ${pageNumber}`;
      settle();
      if (gone && heldFocus) {
        list?.focus();
      }
    },
    setBusy(busy) {
      if (busy) {
        previous.disabled = true;
        next.disabled = true;
      } else {
        settle();
      }
    },
  };
}
