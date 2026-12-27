/** Accessibility and state contracts of the shared components. */
import { CircleAlert, FolderOpen } from 'lucide';
import Modal from 'bootstrap/js/src/modal.js';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { avatar, initials } from '../../src/shared/components/avatar.js';
import { setButtonBusy } from '../../src/shared/components/busy-button.js';
import { confirmAction } from '../../src/shared/components/confirm-dialog.js';
import { emptyState } from '../../src/shared/components/empty-state.js';
import { icon } from '../../src/shared/components/icon.js';
import { showToast } from '../../src/shared/components/toast.js';
import { el } from '../../src/shared/utils/dom.js';

afterEach(() => {
  vi.useRealTimers();
  document.body.replaceChildren();
});

describe('icon', () => {
  it('is hidden from assistive technology when it only decorates a label', () => {
    const svg = icon(CircleAlert);

    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.hasAttribute('role')).toBe(false);
    expect(svg.getAttribute('class')).toBe('nx-icon');
  });

  it('is announced by its label when it stands alone', () => {
    const svg = icon(CircleAlert, { label: 'Atenção', className: 'nx-icon--lg' });

    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe('Atenção');
    expect(svg.hasAttribute('aria-hidden')).toBe(false);
    expect(svg.getAttribute('class')).toBe('nx-icon nx-icon--lg');
  });

  it('leaves its size to the stylesheet', () => {
    const svg = icon(CircleAlert);

    expect(svg.hasAttribute('width')).toBe(false);
    expect(svg.hasAttribute('height')).toBe(false);
  });
});

describe('initials', () => {
  it.each([
    ['Ana Souza', 'AS'],
    ['ana maria de souza', 'AS'],
    ['  Bruno  ', 'B'],
    ['Ítalo Árabe', 'ÍÁ'],
    ['Ñandú', 'Ñ'],
    ['李 小龍', '李小'],
    ['😀 Emoji', '😀E'],
    ['', ''],
    [null, ''],
    [undefined, ''],
  ])('of %j is %j', (name, expected) => {
    expect(initials(name)).toBe(expected);
  });
});

describe('avatar', () => {
  it('shows initials and stays out of the accessibility tree', () => {
    const node = avatar({ name: 'Ana Souza', size: 'lg' });

    expect(node.textContent).toBe('AS');
    expect(node.getAttribute('aria-hidden')).toBe('true');
    expect(node.className).toBe('nx-avatar nx-avatar--lg');
  });

  it('shows a person icon when there is no name', () => {
    const node = avatar();

    expect(node.textContent).toBe('');
    expect(node.querySelector('svg.nx-icon')).not.toBeNull();
    expect(node.className).toBe('nx-avatar');
  });

  it('writes a hostile name as text', () => {
    const node = avatar({ name: '<img/src=x> <script>' });

    expect(node.querySelector('img, script')).toBeNull();
    expect(node.textContent).toBe('<<');
  });
});

describe('setButtonBusy', () => {
  it('blocks a second activation while the request is in flight', () => {
    const button = el('button', { text: 'Salvar' });

    setButtonBusy(button, true);

    expect(button.disabled).toBe(true);
    expect(button.getAttribute('aria-busy')).toBe('true');
    expect(button.classList.contains('nx-btn--loading')).toBe(true);
  });

  it('releases the button afterwards', () => {
    const button = el('button', { text: 'Salvar' });
    setButtonBusy(button, true);

    setButtonBusy(button, false);

    expect(button.disabled).toBe(false);
    expect(button.hasAttribute('aria-busy')).toBe(false);
    expect(button.classList.contains('nx-btn--loading')).toBe(false);
  });
});

describe('emptyState', () => {
  it('says why the area is empty and offers the next step', () => {
    const action = el('button', { text: 'Criar projeto' });

    const node = emptyState({
      iconNode: FolderOpen,
      title: 'Nenhum projeto por aqui',
      description: 'Crie o primeiro projeto.',
      actions: [action],
    });

    expect(node.querySelector('.nx-empty-state__title').textContent).toBe(
      'Nenhum projeto por aqui',
    );
    expect(node.querySelector('.nx-empty-state__description').textContent).toBe(
      'Crie o primeiro projeto.',
    );
    expect(node.querySelector('.nx-empty-state__actions').contains(action)).toBe(true);
  });

  it('omits the description and the actions that were not given', () => {
    const node = emptyState({ iconNode: FolderOpen, title: 'Sem tarefas' });

    expect(node.querySelector('.nx-empty-state__description')).toBeNull();
    expect(node.querySelector('.nx-empty-state__actions')).toBeNull();
  });
});

describe('showToast', () => {
  it('announces an error assertively and keeps it until dismissed', () => {
    vi.useFakeTimers();
    const toast = showToast({
      variant: 'danger',
      title: 'Não foi possível sair',
      message: 'Tente de novo.',
    });

    expect(toast.getAttribute('role')).toBe('alert');
    expect(toast.getAttribute('aria-live')).toBe('assertive');
    expect(toast.getAttribute('aria-atomic')).toBe('true');
    expect(toast.querySelector('.btn-close').getAttribute('aria-label')).toBe('Fechar notificação');
    expect(document.querySelector('.nx-toast-region').contains(toast)).toBe(true);

    // Ten minutes later it is still there: an error that vanishes unread is no message at all.
    vi.advanceTimersByTime(600_000);
    expect(toast.isConnected).toBe(true);
    expect(toast.classList.contains('show')).toBe(true);

    toast.querySelector('.btn-close').click();
    vi.runAllTimers();
    expect(toast.isConnected).toBe(false);
  });

  it('announces a success politely and closes it by itself', () => {
    vi.useFakeTimers();
    const toast = showToast({ variant: 'success', title: 'Convite revogado' });

    expect(toast.getAttribute('role')).toBe('status');
    expect(toast.getAttribute('aria-live')).toBe('polite');
    expect(toast.querySelector('.nx-toast__message')).toBeNull();

    vi.advanceTimersByTime(5_000);
    expect(toast.isConnected).toBe(true);
    vi.runAllTimers();
    expect(toast.isConnected).toBe(false);
  });

  it('stacks toasts in one region and writes their text as text', () => {
    showToast({ title: 'Primeiro' });
    const second = showToast({ title: '<b>Segundo</b>', message: '<img src=x>' });

    expect(document.querySelectorAll('.nx-toast-region')).toHaveLength(1);
    expect(document.querySelectorAll('.nx-toast')).toHaveLength(2);
    expect(second.querySelector('b, img')).toBeNull();
    expect(second.querySelector('.nx-toast__title').textContent).toBe('<b>Segundo</b>');
  });
});

describe('confirmAction', () => {
  const ask = () =>
    confirmAction({
      title: 'Arquivar o projeto Atlas?',
      message: 'O projeto sai da lista de ativos.',
      confirmLabel: 'Arquivar projeto',
      destructive: true,
    });

  const dialog = () => /** @type {HTMLElement} */ (document.querySelector('.modal'));
  const button = (label) =>
    [...dialog().querySelectorAll('button')].find((node) => node.textContent === label);

  it('is a dialog named by its question and described by its consequence', async () => {
    vi.useFakeTimers();
    const answer = ask();
    vi.runAllTimers();

    expect(dialog().getAttribute('role')).toBe('dialog');
    expect(dialog().getAttribute('aria-modal')).toBe('true');
    const title = document.getElementById(dialog().getAttribute('aria-labelledby'));
    const message = document.getElementById(dialog().getAttribute('aria-describedby'));
    expect(title.textContent).toBe('Arquivar o projeto Atlas?');
    expect(message.textContent).toBe('O projeto sai da lista de ativos.');
    expect(button('Arquivar projeto').classList.contains('btn-danger')).toBe(true);
    // The safe choice has the focus, so Enter right after opening does not destroy anything.
    expect(document.activeElement).toBe(button('Cancelar'));

    button('Cancelar').click();
    vi.runAllTimers();
    await expect(answer).resolves.toBe(false);
  });

  it('answers true when the confirm button closes it, and removes itself', async () => {
    vi.useFakeTimers();
    const answer = ask();
    vi.runAllTimers();

    button('Arquivar projeto').click();
    vi.runAllTimers();

    await expect(answer).resolves.toBe(true);
    expect(document.querySelector('.modal')).toBeNull();
  });

  it('answers false when dismissed with Escape', async () => {
    vi.useFakeTimers();
    const answer = ask();
    vi.runAllTimers();

    dialog().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    vi.runAllTimers();

    await expect(answer).resolves.toBe(false);
  });

  /**
   * Bootstrap ignores `hide()` while the dialog is still opening. A confirm click in that window
   * closes nothing, and must not be remembered: the person who then cancels has cancelled. The
   * transition takes no time in this environment, so the state Bootstrap is in during it is set
   * directly on the instance.
   */
  it('does not remember a confirm click that closed nothing', async () => {
    vi.useFakeTimers();
    const answer = ask();
    vi.runAllTimers();
    const modal = Modal.getInstance(dialog());

    modal._isTransitioning = true;
    button('Arquivar projeto').click();
    vi.runAllTimers();
    expect(document.querySelector('.modal')).not.toBeNull();

    modal._isTransitioning = false;
    button('Cancelar').click();
    vi.runAllTimers();

    await expect(answer).resolves.toBe(false);
  });
});
