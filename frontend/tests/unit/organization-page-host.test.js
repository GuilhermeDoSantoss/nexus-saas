/**
 * O que as partes de uma página de organização pedem à página: uma atualização para todas, um jeito
 * de informar uma alteração recusada, e uma reação à recusa que encerra o que a página pode mostrar
 * (a organização foi suspensa, não é mais da pessoa, ou o que a página mostrava dentro dela se
 * foi).
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { createOrganizationPageHost } from '../../src/shared/components/organization-page-host.js';
import { renderOrganizationNav } from '../../src/shared/components/organization-nav.js';
import { SUSPENDED_CODE } from '../../src/shared/components/organization-states.js';
import { el } from '../../src/shared/utils/dom.js';

const AURORA = {
  id: '7f3c1d52-9a4e-4b6f-8d21-0c5e9a7b3f10',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};

const suspended = () => new ApiError({ status: 403, code: SUSPENDED_CODE });
const organizationGone = () => new ApiError({ status: 404, code: 'tenant.not_found' });
const projectGone = () => new ApiError({ status: 404, code: 'project.not_found' });
const refused = () => new ApiError({ status: 409, code: 'project.archived' });

let content;
let navigation;
let refresh;
let cancel;

/** A página como está com as partes na tela: um controle dentro do conteúdo tem o foco. */
function page(options = {}) {
  const host = createOrganizationPageHost({
    content,
    navigation,
    section: 'projects',
    organization: AURORA,
    pageTitle: 'Projetos · Nexus',
    refresh,
    cancel,
    ...options,
  });
  return host;
}

const toasts = () =>
  [...document.querySelectorAll('.toast')].map((toast) => ({
    title: toast.querySelector('.nx-toast__title').textContent,
    message: toast.querySelector('.nx-toast__message')?.textContent,
    danger: toast.classList.contains('nx-toast--danger'),
  }));

beforeEach(() => {
  navigation = el('nav', { attrs: { hidden: true } });
  content = el('div', { attrs: { 'aria-busy': 'true' } }, [
    el('button', { text: 'Arquivar', attrs: { type: 'button' } }),
  ]);
  document.body.append(navigation, el('main', { attrs: { tabindex: '-1' } }, [content]));
  renderOrganizationNav(navigation, { organization: AURORA, current: 'projects' });
  document.title = 'Projetos · Estúdio Aurora · Nexus';
  refresh = vi.fn();
  cancel = vi.fn();
});

afterEach(() => {
  document.body.replaceChildren();
});

describe('createOrganizationPageHost', () => {
  describe('refresh', () => {
    it('reads the parts again while the page shows them', () => {
      const host = page();

      host.refresh();

      expect(refresh).toHaveBeenCalledTimes(1);
      expect(host.hasLeft()).toBe(false);
    });

    it('asks the organization for nothing once the page has left', () => {
      const host = page();
      host.leavesPage(suspended());

      host.refresh();

      expect(refresh).not.toHaveBeenCalled();
    });
  });

  describe('leavesPage', () => {
    it('answers false, and touches nothing, for a refusal that is about one change', () => {
      const host = page();

      expect(host.leavesPage(refused())).toBe(false);

      expect(host.hasLeft()).toBe(false);
      expect(cancel).not.toHaveBeenCalled();
      expect(content.querySelector('button').textContent).toBe('Arquivar');
      expect(navigation.hidden).toBe(false);
    });

    it.each([
      ['something that is no refusal', new TypeError('x')],
      ['a cancellation', new DOMException('Aborted', 'AbortError')],
      ['nothing', undefined],
    ])('answers false for %s', (_, error) => {
      expect(page().leavesPage(error)).toBe(false);
    });

    it('replaces the parts with the suspension, and offers no section any longer', () => {
      const host = page();

      expect(host.leavesPage(suspended())).toBe(true);

      expect(host.hasLeft()).toBe(true);
      expect(cancel).toHaveBeenCalledTimes(1);
      expect(content.querySelector('h1').textContent).toBe('Estúdio Aurora está suspensa');
      expect(content.querySelector('button')).toBeNull();
      expect(content.hasAttribute('aria-busy')).toBe(false);
      expect(navigation.hidden).toBe(true);
      expect(navigation.querySelector('a')).toBeNull();
      expect(document.title).toBe('Projetos · Nexus');
    });

    it('says the organization was not found when it is no longer of the person', () => {
      const host = page();

      expect(host.leavesPage(organizationGone())).toBe(true);

      expect(content.querySelector('h1').textContent).toBe('Não encontramos esta organização');
      expect(navigation.hidden).toBe(true);
      expect(document.title).toBe('Projetos · Nexus');
    });

    it('draws the state once when two reads bring the same news', () => {
      const host = page();
      host.leavesPage(suspended());
      const drawn = content.firstElementChild;

      expect(host.leavesPage(organizationGone())).toBe(true);

      expect(cancel).toHaveBeenCalledTimes(1);
      expect(content.firstElementChild).toBe(drawn);
      expect(content.querySelector('h1').textContent).toBe('Estúdio Aurora está suspensa');
    });

    it('moves the focus to the main region when the control that had it leaves', () => {
      const host = page();
      content.querySelector('button').focus();

      host.leavesPage(suspended());

      expect(document.activeElement).toBe(document.querySelector('main'));
    });

    it('leaves the focus where it is when it was outside the parts', () => {
      const outside = el('button', { text: 'Conta', attrs: { type: 'button' } });
      document.body.prepend(outside);
      outside.focus();
      const host = page();

      host.leavesPage(suspended());

      expect(document.activeElement).toBe(outside);
    });
  });

  describe('with an exit of its own', () => {
    const exit = {
      matches: (error) => error.code === 'project.not_found',
      state: () => [el('h1', { text: 'Não encontramos este projeto' })],
    };

    it('shows the state of the exit and keeps the sections of the organization', () => {
      const host = page({ exit });

      expect(host.leavesPage(projectGone())).toBe(true);

      expect(host.hasLeft()).toBe(true);
      expect(cancel).toHaveBeenCalledTimes(1);
      expect(content.querySelector('h1').textContent).toBe('Não encontramos este projeto');
      // A organização continua lá: a navegação dela e o título que a nomeia ficam.
      expect(navigation.hidden).toBe(false);
      expect(navigation.querySelectorAll('a').length).toBeGreaterThan(0);
      expect(document.title).toBe('Projetos · Estúdio Aurora · Nexus');
    });

    it('still reacts to the suspension of the organization as every page does', () => {
      const host = page({ exit });

      expect(host.leavesPage(suspended())).toBe(true);

      expect(content.querySelector('h1').textContent).toBe('Estúdio Aurora está suspensa');
      expect(navigation.hidden).toBe(true);
    });

    it('is not taken by a page that has no exit', () => {
      expect(page().leavesPage(projectGone())).toBe(false);
    });
  });

  describe('reportFailure', () => {
    it('tells the person what was refused and brings the page up to date', () => {
      const host = page();

      host.reportFailure(refused(), {
        'project.archived': { title: 'Este projeto está arquivado', message: 'Nada foi alterado.' },
      });

      expect(toasts()).toEqual([
        { title: 'Este projeto está arquivado', message: 'Nada foi alterado.', danger: true },
      ]);
      expect(refresh).toHaveBeenCalledTimes(1);
    });

    it('never shows what the server wrote: an unknown code gets the text of its status', () => {
      const host = page();

      host.reportFailure(
        new ApiError({ status: 409, code: 'something.new', detail: '<b>internal detail</b>' }),
      );

      expect(toasts()).toHaveLength(1);
      expect(document.body.textContent).not.toContain('internal detail');
      expect(refresh).toHaveBeenCalledTimes(1);
    });

    it('never says that nothing changed when it is not known, and points to the page', () => {
      const host = page();

      host.reportFailure(networkError({ write: true }), {
        'project.archived': { title: 'Este projeto está arquivado', message: 'Nada foi alterado.' },
      });

      const [{ title, message }] = toasts();
      expect(title).toBe('Não foi possível confirmar o resultado da operação');
      expect(message).toContain('pode ter sido feita ou não');
      expect(message).toContain('confira nela a situação atual antes de tentar novamente');
      expect(refresh).toHaveBeenCalledTimes(1);
    });

    it('says nothing in a notice when the refusal ended the page: the state says it', () => {
      const host = page();

      host.reportFailure(suspended());

      expect(toasts()).toEqual([]);
      expect(refresh).not.toHaveBeenCalled();
      expect(content.querySelector('h1').textContent).toBe('Estúdio Aurora está suspensa');
    });

    it('says nothing for a cancellation', () => {
      const host = page();

      host.reportFailure(new DOMException('Aborted', 'AbortError'));

      expect(toasts()).toEqual([]);
      expect(refresh).not.toHaveBeenCalled();
    });

    it('leaves the page as it is when the session ended, which is announced elsewhere', () => {
      const host = page();
      const sessionLost = new ApiError({ status: 401, code: 'authentication.required' });
      sessionLost.sessionLossAnnounced = true;

      host.reportFailure(sessionLost);

      expect(toasts()).toEqual([]);
      expect(refresh).not.toHaveBeenCalled();
      expect(content.querySelector('button').textContent).toBe('Arquivar');
    });
  });
});
