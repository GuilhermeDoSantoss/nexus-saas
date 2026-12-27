/** The previous and next control of a list paginated by cursor. */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { paginationControl } from '../../src/shared/components/pagination.js';

afterEach(() => {
  document.body.replaceChildren();
});

/**
 * @param {object} [options]
 * @param {HTMLElement} [options.list] the list the control pages through
 */
function control({ list } = {}) {
  const onPrevious = vi.fn();
  const onNext = vi.fn();
  const pagination = paginationControl({
    label: 'Páginas da lista de projetos',
    onPrevious,
    onNext,
    list,
  });
  document.body.append(pagination.element);
  const [previous, next] = pagination.element.querySelectorAll('button');
  const status = pagination.element.querySelector('[role="status"]');
  return { pagination, previous, next, status, onPrevious, onNext };
}

describe('paginationControl', () => {
  it('is a navigation named after its list, with two real buttons', () => {
    const { pagination, previous, next } = control();

    expect(pagination.element.tagName).toBe('NAV');
    expect(pagination.element.getAttribute('aria-label')).toBe('Páginas da lista de projetos');
    expect(previous.textContent).toBe('Anterior');
    expect(next.textContent).toBe('Próxima');
    expect(previous.getAttribute('type')).toBe('button');
    expect(next.getAttribute('type')).toBe('button');
    // The arrows only decorate the labels.
    for (const svg of pagination.element.querySelectorAll('svg')) {
      expect(svg.getAttribute('aria-hidden')).toBe('true');
    }
  });

  it('stays out of the page until a list has more than one page', () => {
    const { pagination } = control();
    expect(pagination.element.hidden).toBe(true);

    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: false });
    expect(pagination.element.hidden).toBe(true);

    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });
    expect(pagination.element.hidden).toBe(false);
  });

  it('stays visible on the last page, so the person can go back', () => {
    const { pagination } = control();

    pagination.update({ pageNumber: 3, hasPrevious: true, hasNext: false });

    expect(pagination.element.hidden).toBe(false);
  });

  it('disables the move the list does not offer and announces the page on screen', () => {
    const { pagination, previous, next, status } = control();

    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });
    expect(previous.disabled).toBe(true);
    expect(next.disabled).toBe(false);
    expect(status.textContent).toBe('Página 1');

    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: false });
    expect(previous.disabled).toBe(false);
    expect(next.disabled).toBe(true);
    expect(status.textContent).toBe('Página 2');
  });

  it('asks for the move once and blocks both directions until the page arrives', () => {
    const { pagination, previous, next, onNext, onPrevious } = control();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });

    next.click();
    next.click();
    previous.click();

    expect(onNext).toHaveBeenCalledTimes(1);
    expect(onPrevious).not.toHaveBeenCalled();
    expect(next.getAttribute('aria-busy')).toBe('true');
    expect(next.disabled).toBe(true);
    expect(previous.disabled).toBe(true);
    expect(previous.hasAttribute('aria-busy')).toBe(false);

    pagination.update({ pageNumber: 3, hasPrevious: true, hasNext: true });
    expect(next.hasAttribute('aria-busy')).toBe(false);
    expect(next.disabled).toBe(false);
    expect(previous.disabled).toBe(false);
  });

  it('keeps the focus on the button that was pressed when it can still be used', () => {
    const { pagination, next } = control();
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });
    next.focus();

    next.click();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });

    expect(document.activeElement).toBe(next);
  });

  it('moves the focus to the other button when the pressed one reached the end', () => {
    const { pagination, previous, next } = control();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });
    next.focus();

    next.click();
    pagination.update({ pageNumber: 3, hasPrevious: true, hasNext: false });

    expect(document.activeElement).toBe(previous);
  });

  it('leaves the focus where the person took it while the page was loading', () => {
    const { pagination, next } = control();
    const search = document.createElement('input');
    document.body.append(search);
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });
    next.focus();

    next.click();
    search.focus();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });

    expect(document.activeElement).toBe(search);
  });

  it('moves the focus to the list when the control disappears while holding it', () => {
    // Somebody archived projects meanwhile: the page before is now the only one, the control
    // goes away, and the focus would be dropped to the top of the document.
    const list = document.createElement('ul');
    list.tabIndex = -1;
    document.body.append(list);
    const { pagination, previous } = control({ list });
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: false });
    previous.focus();

    previous.click();
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: false });

    expect(pagination.element.hidden).toBe(true);
    expect(document.activeElement).toBe(list);
  });

  it('leaves the focus alone when the control disappears while the person is elsewhere', () => {
    const list = document.createElement('ul');
    list.tabIndex = -1;
    const search = document.createElement('input');
    document.body.append(list, search);
    const { pagination, previous } = control({ list });
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: false });
    previous.focus();

    previous.click();
    search.focus();
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: false });

    expect(document.activeElement).toBe(search);
  });

  it('does not move the focus to the list while the control stays on screen', () => {
    const list = document.createElement('ul');
    list.tabIndex = -1;
    document.body.append(list);
    const { pagination, next } = control({ list });
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });
    next.focus();

    next.click();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });

    expect(document.activeElement).toBe(next);
  });

  it('does not take the focus when the page changed for another reason', () => {
    const { pagination, previous, next } = control();
    const search = document.createElement('input');
    document.body.append(search);
    search.focus();

    // A new search loaded the first page: nobody pressed a button of the control.
    pagination.update({ pageNumber: 1, hasPrevious: false, hasNext: true });

    expect(document.activeElement).toBe(search);
    expect(document.activeElement).not.toBe(previous);
    expect(document.activeElement).not.toBe(next);
  });

  it('returns to the position it had when a move fails', () => {
    const { pagination, previous, next, status } = control();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });
    next.focus();

    next.click();
    pagination.setBusy(false);

    expect(next.hasAttribute('aria-busy')).toBe(false);
    expect(next.disabled).toBe(false);
    expect(previous.disabled).toBe(false);
    expect(status.textContent).toBe('Página 2');
    expect(document.activeElement).toBe(next);
  });

  it('can be blocked by the screen while the list reloads', () => {
    const { pagination, previous, next } = control();
    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: true });

    pagination.setBusy(true);
    expect(previous.disabled).toBe(true);
    expect(next.disabled).toBe(true);

    pagination.update({ pageNumber: 2, hasPrevious: true, hasNext: false });
    expect(previous.disabled).toBe(false);
    expect(next.disabled).toBe(true);
  });
});
