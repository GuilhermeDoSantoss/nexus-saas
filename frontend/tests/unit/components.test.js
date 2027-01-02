/** Os contratos de acessibilidade e de estado dos componentes compartilhados. */
import { CircleAlert, FolderOpen } from 'lucide';
import Modal from 'bootstrap/js/src/modal.js';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { avatar, avatarTone, initials } from '../../src/shared/components/avatar.js';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { onSessionLost, request } from '../../src/shared/api/http-client.js';
import {
  holdUntilRedrawn,
  runWhileBusy,
  setButtonBusy,
} from '../../src/shared/components/busy-button.js';
import { confirmAction } from '../../src/shared/components/confirm-dialog.js';
import { emptyState } from '../../src/shared/components/empty-state.js';
import { errorState } from '../../src/shared/components/error-state.js';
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
  it('carries the initials for the stylesheet to draw and stays out of the accessibility tree', () => {
    const node = avatar({ name: 'Ana Souza', size: 'lg' });

    expect(node.dataset.initials).toBe('AS');
    expect(node.getAttribute('aria-hidden')).toBe('true');
    expect(node.className).toBe('nx-avatar nx-avatar--lg');
  });

  it('adds no text to the control it sits in, whose visible label is the name next to it', () => {
    const control = el('button', {}, [
      avatar({ name: 'Bruno Lima' }),
      el('span', { text: 'Bruno Lima' }),
    ]);

    expect(control.textContent).toBe('Bruno Lima');
  });

  it('colors the same name the same way, however it was typed', () => {
    const tone = avatar({ name: 'João Pires' }).dataset.tone;

    expect(tone).toBe(String(avatarTone('João Pires')));
    expect(avatarTone('  João   Pires ')).toBe(avatarTone('João Pires'));
    expect(avatarTone('João Pires'.normalize('NFD'))).toBe(avatarTone('João Pires'));
  });

  it('uses only the colors the stylesheet has, and every one of them', () => {
    const tones = new Set(Array.from({ length: 200 }, (_, index) => avatarTone(`Pessoa ${index}`)));
    tones.add(avatarTone('x'.repeat(5000)));

    expect([...tones].sort()).toEqual([1, 2, 3, 4, 5, 6]);
  });

  it('shows a person icon when there is no name', () => {
    const node = avatar();

    expect(node.hasAttribute('data-tone')).toBe(false);
    expect(node.hasAttribute('data-initials')).toBe(false);
    expect(node.textContent).toBe('');
    expect(node.querySelector('svg.nx-icon')).not.toBeNull();
    expect(node.className).toBe('nx-avatar');
  });

  it('keeps a hostile name as data', () => {
    const node = avatar({ name: '<img/src=x> <script>' });

    expect(node.querySelector('img, script')).toBeNull();
    expect(node.children).toHaveLength(0);
    expect(node.dataset.initials).toBe('<<');
  });
});

describe('holdUntilRedrawn', () => {
  it('takes no other activation until the entry is redrawn, and keeps the focus', async () => {
    const button = el('button', { text: 'Concluir' });
    document.body.append(button);
    button.focus();
    let drawn = () => {};
    const held = holdUntilRedrawn(button, new Promise((resolve) => (drawn = resolve)));
    const action = vi.fn();

    await runWhileBusy(button, action);

    expect(action).not.toHaveBeenCalled();
    expect(button.classList.contains('nx-btn--loading')).toBe(true);
    // Um botão desabilitado perderia o foco, e a lista que o redesenha não o encontraria.
    expect(button.disabled).toBe(false);
    expect(document.activeElement).toBe(button);

    drawn();
    await held;
    await runWhileBusy(button, action);
    expect(action).toHaveBeenCalledTimes(1);
    expect(button.classList.contains('nx-btn--loading')).toBe(false);
  });

  it('releases the button when the entry could not be redrawn', async () => {
    const button = el('button', { text: 'Concluir' });

    await expect(holdUntilRedrawn(button, Promise.reject(new Error('not read')))).rejects.toThrow(
      'not read',
    );

    expect(button.hasAttribute('aria-busy')).toBe(false);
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

  /**
   * O que um navegador faz com um botão em foco que fica desabilitado: o foco é deixado no
   * documento, sem nenhum evento (medido no Chromium; o jsdom o mantém no botão).
   */
  const dropFocusAsABrowserDoes = (button) => button.blur();

  it('gives the focus back to a button that had it, when the browser took it away', () => {
    const button = el('button', { text: 'Salvar' });
    document.body.append(button);
    button.focus();
    setButtonBusy(button, true);
    dropFocusAsABrowserDoes(button);
    expect(document.activeElement).toBe(document.body);

    setButtonBusy(button, false);

    expect(document.activeElement).toBe(button);
  });

  it('leaves the focus where it went while the button was busy', () => {
    // A pessoa seguiu em frente, ou um componente tomou o foco de propósito (um campo com erro).
    const button = el('button', { text: 'Salvar' });
    const field = el('input');
    document.body.append(button, field);
    button.focus();
    setButtonBusy(button, true);
    field.focus();

    setButtonBusy(button, false);

    expect(document.activeElement).toBe(field);
  });

  it('does not take the focus for a button that did not have it', () => {
    const button = el('button', { text: 'Salvar' });
    document.body.append(button);
    setButtonBusy(button, true);

    setButtonBusy(button, false);

    expect(document.activeElement).toBe(document.body);
  });

  it('gives the focus back once: a later release without the focus takes nothing', () => {
    const button = el('button', { text: 'Salvar' });
    document.body.append(button);
    button.focus();
    setButtonBusy(button, true);
    setButtonBusy(button, false);
    button.blur();

    setButtonBusy(button, true);
    setButtonBusy(button, false);

    expect(document.activeElement).toBe(document.body);
  });
});

describe('runWhileBusy', () => {
  it('runs the action once, however many times the button is activated meanwhile', async () => {
    const button = el('button', { text: 'Arquivar' });
    let finish;
    const action = vi.fn(() => new Promise((resolve) => (finish = resolve)));

    const first = runWhileBusy(button, action);
    const second = runWhileBusy(button, action);

    expect(action).toHaveBeenCalledTimes(1);
    expect(button.disabled).toBe(true);
    await expect(second).resolves.toBeUndefined();

    finish('archived');
    await expect(first).resolves.toBe('archived');
    expect(button.disabled).toBe(false);
    expect(button.hasAttribute('aria-busy')).toBe(false);
  });

  it('releases the button when the action fails, and lets the failure through', async () => {
    const button = el('button', { text: 'Arquivar' });
    const failure = new Error('refused');

    await expect(runWhileBusy(button, () => Promise.reject(failure))).rejects.toBe(failure);

    expect(button.disabled).toBe(false);
    expect(button.hasAttribute('aria-busy')).toBe(false);
  });

  it('runs again on a later activation', async () => {
    const button = el('button', { text: 'Arquivar' });
    const action = vi.fn().mockResolvedValue(null);

    await runWhileBusy(button, action);
    await runWhileBusy(button, action);

    expect(action).toHaveBeenCalledTimes(2);
  });
});

describe('errorState', () => {
  /** Um texto que só a API poderia ter escrito; o estado nunca pode mostrá-lo. */
  const internal = 'NullPointerException at ProjectController.java:42';
  const unavailable = () =>
    new ApiError({
      status: 503,
      code: 'platform.dependency_unavailable',
      detail: internal,
      correlationId: 'c0ffee00-0000-4000-8000-000000000001',
    });

  it('announces what happened, in the words of the interface', () => {
    const state = errorState(unavailable());

    const alert = state.querySelector('[role="alert"]');
    expect(alert.querySelector('h2').textContent).toBe('Serviço temporariamente indisponível');
    expect(alert.textContent).toContain('Tente novamente em instantes.');
    expect(state.textContent).not.toContain('NullPointerException');
    expect(state.textContent).not.toContain('platform.dependency_unavailable');
  });

  it('shows the support code of a failure of the service, as text', () => {
    const state = errorState(unavailable());

    expect(state.querySelector('.nx-code').textContent).toBe(
      'c0ffee00-0000-4000-8000-000000000001',
    );
  });

  it('shows no support code for a refusal the person can understand', () => {
    const state = errorState(
      new ApiError({ status: 403, code: 'authorization.permission_denied', correlationId: 'c-1' }),
    );

    expect(state.querySelector('.nx-code')).toBeNull();
    expect(state.textContent).not.toContain('c-1');
  });

  it('offers to try again when trying again can work', () => {
    const onRetry = vi.fn();
    const state = errorState(networkError(), { onRetry });

    const retry = state.querySelector('button');
    expect(retry.textContent).toBe('Tentar novamente');
    expect(retry.getAttribute('type')).toBe('button');
    retry.click();
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it.each([
    [
      'a missing permission',
      new ApiError({ status: 403, code: 'authorization.permission_denied' }),
    ],
    ['an item that does not exist', new ApiError({ status: 404, code: 'project.not_found' })],
  ])('does not offer to try again after %s', (_case, error) => {
    const state = errorState(error, { onRetry: vi.fn() });

    expect(state.querySelector('button')).toBeNull();
  });

  it('offers no retry when the screen gave no way to load again', () => {
    expect(errorState(networkError()).querySelector('button')).toBeNull();
  });

  /** O `401` de uma requisição, como o cliente HTTP o entrega a uma tela. */
  async function sessionEnded() {
    vi.stubGlobal(
      'fetch',
      vi.fn(
        async () =>
          new Response(JSON.stringify({ status: 401, code: 'auth.session_expired' }), {
            status: 401,
            headers: { 'Content-Type': 'application/problem+json' },
          }),
      ),
    );
    try {
      await request('/organizations');
    } catch (error) {
      return error;
    } finally {
      vi.unstubAllGlobals();
    }
    throw new Error('the request was expected to fail');
  }

  it('offers to load again after the session ended, which works once the person is back', async () => {
    const onRetry = vi.fn();

    const state = errorState(await sessionEnded(), { onRetry });

    expect(state.querySelector('h2').textContent).toBe('Sua sessão terminou');
    state.querySelector('button').click();
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('announces the ended session itself when the page does not watch the session', async () => {
    const state = errorState(await sessionEnded());

    expect(state.querySelector('[role="alert"]')).not.toBeNull();
  });

  it('does not announce the ended session a second time when the page is announcing it', async () => {
    const stopListening = onSessionLost(() => {});
    try {
      const state = errorState(await sessionEnded());

      // Desenhado, para a região não ficar vazia, e em silêncio: a página já o disse.
      expect(state.querySelector('h2').textContent).toBe('Sua sessão terminou');
      expect(state.querySelector('[role="alert"]')).toBeNull();
    } finally {
      stopListening();
    }
  });

  it('uses the heading level the screen asks for', () => {
    expect(errorState(networkError(), { headingLevel: 1 }).querySelector('h1')).not.toBeNull();
    expect(errorState(networkError(), { headingLevel: 3 }).querySelector('h3')).not.toBeNull();
  });

  it('uses the texts of the screen for the codes the screen knows', () => {
    const state = errorState(new ApiError({ status: 404, code: 'project.not_found' }), {
      messages: {
        'project.not_found': {
          title: 'Projeto não encontrado',
          message: 'Ele pode ter sido arquivado ou você não participa dele.',
        },
      },
    });

    expect(state.querySelector('h2').textContent).toBe('Projeto não encontrado');
  });

  it('shows the other ways out next to the retry, the retry first', () => {
    const back = el('a', { className: 'btn btn-secondary', text: 'Voltar aos projetos' });
    const state = errorState(networkError(), { onRetry: vi.fn(), actions: [back] });

    const actions = state.querySelector('.nx-error-state__actions');
    expect([...actions.children].map((node) => node.textContent)).toEqual([
      'Tentar novamente',
      'Voltar aos projetos',
    ]);
  });

  it('describes an error that is not of the API without showing anything of it', () => {
    const state = errorState(new TypeError(internal));

    expect(state.querySelector('h2').textContent).toBe('Algo deu errado do nosso lado');
    expect(state.textContent).not.toContain('NullPointerException');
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

  it('takes more than one paragraph, and the colours of a restriction', () => {
    const node = emptyState({
      iconNode: FolderOpen,
      title: 'Organização suspensa',
      description: ['Os dados estão preservados.', 'Fale com quem opera.'],
      attention: true,
    });
    const paragraphs = [...node.querySelectorAll('.nx-empty-state__description')];

    expect(paragraphs.map(({ textContent }) => textContent)).toEqual([
      'Os dados estão preservados.',
      'Fale com quem opera.',
    ]);
    expect(node.classList.contains('nx-empty-state--attention')).toBe(true);
  });

  it('omits the description and the actions that were not given', () => {
    const node = emptyState({ iconNode: FolderOpen, title: 'Sem tarefas' });

    expect(node.className).toBe('nx-empty-state');
    expect(node.querySelector('.nx-empty-state__description')).toBeNull();
    expect(node.querySelector('.nx-empty-state__actions')).toBeNull();
  });

  it('titles a section by default and takes the level the page gives it', () => {
    const inSection = emptyState({ iconNode: FolderOpen, title: 'Sem tarefas' });
    const underPageTitle = emptyState({
      iconNode: FolderOpen,
      title: 'Sem tarefas',
      headingLevel: 2,
    });
    const wholePage = emptyState({ iconNode: FolderOpen, title: 'Sem tarefas', headingLevel: 1 });

    expect(inSection.querySelector('.nx-empty-state__title').tagName).toBe('H3');
    expect(underPageTitle.querySelector('.nx-empty-state__title').tagName).toBe('H2');
    expect(wholePage.querySelector('.nx-empty-state__title').tagName).toBe('H1');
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

    // Dez minutos depois ele continua lá: um erro que some sem ser lido não é mensagem nenhuma.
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
    // A escolha segura tem o foco, e assim um Enter logo depois de abrir não destrói nada.
    expect(document.activeElement).toBe(button('Cancelar'));

    button('Cancelar').click();
    vi.runAllTimers();
    await expect(answer).resolves.toBe(false);
  });

  /**
   * O diálogo só toma o foco quando está na tela. Até lá, uma tecla apertada de novo ativaria outra
   * vez o que ainda o tivesse, e faria a mesma pergunta uma segunda vez por cima da primeira.
   */
  it('takes the focus away from the control that asked, and gives it back with the answer', async () => {
    vi.useFakeTimers();
    const opener = document.createElement('button');
    document.body.append(opener);
    opener.focus();

    const answer = ask();

    expect(document.activeElement).not.toBe(opener);

    vi.runAllTimers();
    button('Cancelar').click();
    vi.runAllTimers();
    await answer;
    expect(document.activeElement).toBe(opener);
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
   * O Bootstrap ignora `hide()` enquanto o diálogo ainda abre. Um clique de confirmação nessa
   * janela não fecha nada, e não pode ser lembrado: a pessoa que depois cancela cancelou. A
   * transição não leva tempo neste ambiente, então o estado em que o Bootstrap fica durante ela é
   * definido diretamente na instância.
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
