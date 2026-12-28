/**
 * What the members list and the invitations list share: how a person is named, how a line of
 * details is written, the order in which a button is released and a failure is reported, and the
 * dialog of a change made through a form.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  attempt,
  dated,
  metaLine,
  nameOf,
  openChangeDialog,
  roleBadge,
} from '../../src/features/members/people-view.js';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { cancellation } from '../../src/shared/utils/cancellation.js';
import { formatDateTime } from '../../src/shared/utils/dates.js';
import { el } from '../../src/shared/utils/dom.js';

afterEach(() => {
  document.body.replaceChildren();
});

describe('nameOf', () => {
  const ID = '9e514062-bf71-40ce-b2a3-51607f8e9da4';

  it('is the name the person signed in with', () => {
    expect(nameOf({ identityId: ID, displayName: 'Ana Souza' })).toBe('Ana Souza');
    expect(nameOf({ identityId: ID, displayName: '  Ana Souza ' })).toBe('Ana Souza');
  });

  it.each([null, undefined, '', '   ', 42])(
    'tells apart a person whose name is %j by the end of the identifier',
    (displayName) => {
      expect(nameOf({ identityId: ID, displayName })).toBe('Pessoa sem nome (final 9da4)');
    },
  );

  it('still names a person when the identifier is missing too', () => {
    expect(nameOf({ identityId: undefined, displayName: null })).toBe('Pessoa sem nome');
  });

  it('says that a member without a name was removed, which is why the name is gone', () => {
    expect(nameOf({ identityId: ID, displayName: null, status: 'REVOKED' })).toBe(
      'Pessoa removida (final 9da4)',
    );
    expect(nameOf({ identityId: undefined, displayName: null, status: 'REVOKED' })).toBe(
      'Pessoa removida',
    );
    // A name that did come is shown whatever the status.
    expect(nameOf({ identityId: ID, displayName: 'Ana Souza', status: 'REVOKED' })).toBe(
      'Ana Souza',
    );
    expect(nameOf({ identityId: ID, displayName: null, status: 'ACTIVE' })).toBe(
      'Pessoa sem nome (final 9da4)',
    );
  });
});

describe('roleBadge', () => {
  it('writes the role in the words of the interface', () => {
    expect(roleBadge('MANAGER').textContent).toBe('Gestor');
    expect(roleBadge('OWNER').textContent).toBe('Proprietário');
  });
});

describe('dated', () => {
  it('writes the day after its prefix, with the instant kept for a machine', () => {
    const element = dated('Entrou em', '2027-01-12T12:00:00Z');

    expect(element.textContent).toBe('Entrou em 12 de jan. de 2027');
    expect(element.querySelector('time').getAttribute('datetime')).toBe('2027-01-12T12:00:00Z');
  });

  it('writes the hour too when the instant is a limit', () => {
    const instant = '2027-01-19T14:03:00Z';

    expect(dated('Vence em', instant, { withTime: true }).textContent).toBe(
      `Vence em ${formatDateTime(instant)}`,
    );
  });

  it.each([null, undefined, 'amanhã'])('answers nothing for %j', (instant) => {
    expect(dated('Saiu em', instant)).toBeNull();
  });
});

describe('metaLine', () => {
  it('joins what is present with a separator a screen reader does not read', () => {
    const line = metaLine([
      dated('Criado em', '2027-01-12T12:00:00Z'),
      null,
      false,
      dated('Vence em', '2027-01-19T12:00:00Z'),
    ]);

    expect(line.textContent).toBe('Criado em 12 de jan. de 2027 · Vence em 19 de jan. de 2027');
    const separators = [...line.querySelectorAll('[aria-hidden="true"]')];
    expect(separators.map((node) => node.textContent)).toEqual([' · ']);
  });

  it('is an empty line, with no stray separator, when nothing is present', () => {
    expect(metaLine([null, false]).textContent).toBe('');
  });
});

describe('attempt', () => {
  const button = () => {
    const node = /** @type {HTMLButtonElement} */ (
      el('button', { text: 'Remover', attrs: { type: 'button' } })
    );
    document.body.append(node);
    node.focus();
    return node;
  };

  it('answers true when the request succeeds and reports nothing', async () => {
    const onFailure = vi.fn();

    await expect(attempt(button(), () => Promise.resolve(), onFailure)).resolves.toBe(true);
    expect(onFailure).not.toHaveBeenCalled();
  });

  it('keeps the button busy while the request runs', async () => {
    const node = button();
    let finish;
    const running = attempt(
      node,
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
      vi.fn(),
    );

    expect(node.disabled).toBe(true);
    finish();
    await running;
    expect(node.disabled).toBe(false);
  });

  it('answers false and hands the failure over, once', async () => {
    const failure = new Error('refused');
    const onFailure = vi.fn();

    await expect(attempt(button(), () => Promise.reject(failure), onFailure)).resolves.toBe(false);
    expect(onFailure).toHaveBeenCalledTimes(1);
    expect(onFailure).toHaveBeenCalledWith(failure);
  });

  it('reports a failure that is not an object too', async () => {
    const onFailure = vi.fn();

    await attempt(button(), () => Promise.reject(undefined), onFailure);

    expect(onFailure).toHaveBeenCalledWith(undefined);
  });

  /**
   * The order that keeps the keyboard focus: the report redraws the list and removes the button,
   * so the button must already be released, with the focus back on it, when the report runs.
   */
  it('reports the failure only after the button was released and has the focus back', async () => {
    const node = button();
    const seen = [];

    await attempt(
      node,
      () => Promise.reject(new Error('refused')),
      () => seen.push({ disabled: node.disabled, focused: document.activeElement === node }),
    );

    expect(seen).toEqual([{ disabled: false, focused: true }]);
  });
});

describe('openChangeDialog', () => {
  const MESSAGES = {
    'organization.last_owner': {
      title: 'A organização precisa de uma pessoa proprietária',
      message: 'Hoje só há uma pessoa proprietária ativa.',
    },
  };

  const modal = () => /** @type {HTMLElement} */ (document.querySelector('.modal'));
  const closeButton = () => /** @type {HTMLElement} */ (modal().querySelector('.btn-close'));
  const cancel = () =>
    /** @type {HTMLButtonElement} */ (
      [...modal().querySelectorAll('button')].find((node) => node.textContent === 'Cancelar')
    );
  const form = () => /** @type {HTMLFormElement} */ (modal().querySelector('form'));
  const formError = () => modal()?.querySelector('form [role="alert"]') ?? null;
  const escape = () =>
    modal().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  /** Lets the handlers that follow a settled submission run. */
  const settled = () => new Promise((resolve) => setTimeout(resolve, 0));
  const gone = () => vi.waitFor(() => expect(document.querySelector('.modal')).toBeNull());

  /** A promise settled by the test, standing for a request in flight. */
  function deferred() {
    let resolve;
    let reject;
    const promise = new Promise((onResolve, onReject) => {
      resolve = onResolve;
      reject = onReject;
    });
    return { promise, resolve, reject };
  }

  /** What the dialog asks of the page, recorded. */
  const pageStub = () => ({
    refresh: vi.fn(),
    reportFailure: vi.fn(),
    leavesPage: vi.fn(() => false),
  });

  /** Opens the dialog over a page stub and waits until it can be operated. */
  async function open({ send, onDone = vi.fn(), page = pageStub(), validate } = {}) {
    const email = /** @type {HTMLInputElement} */ (
      el('input', { attrs: { type: 'text', name: 'email', id: 'email' } })
    );
    openChangeDialog({
      page,
      title: 'Convidar pessoa',
      fields: [el('label', { text: 'E-mail', attrs: { for: 'email' } }), email],
      submitLabel: 'Criar convite',
      initialFocus: email,
      send,
      onDone,
      form: { messages: MESSAGES, validate },
    });
    await new Promise((resolve) =>
      modal().addEventListener('shown.bs.modal', resolve, { once: true }),
    );
    return { page, onDone, email };
  }

  const refusal = (code, status = 409) => new ApiError({ status, code, write: true });

  it('is a form with what the caller shows above its two buttons', async () => {
    const { email } = await open({ send: vi.fn() });

    expect(modal().querySelector('.modal-title').textContent).toBe('Convidar pessoa');
    expect(form().contains(email)).toBe(true);
    expect([...form().querySelectorAll('button')].map((node) => node.textContent)).toEqual([
      'Criar convite',
      'Cancelar',
    ]);
    expect(document.activeElement).toBe(email);
  });

  /**
   * The answer is shown in the dialog and nowhere else, and the change cannot be called back: a
   * dialog closed meanwhile would take the answer with it.
   */
  it('cannot be left while the change is in flight', async () => {
    const request = deferred();
    const { page } = await open({ send: () => request.promise });

    form().requestSubmit();
    await settled();

    expect(closeButton().hidden).toBe(true);
    expect(cancel().disabled).toBe(true);
    escape();
    modal().dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    modal().dispatchEvent(new MouseEvent('click', { bubbles: true }));
    cancel().click();
    await settled();
    expect(modal().classList.contains('show')).toBe(true);
    expect(page.refresh).not.toHaveBeenCalled();

    request.reject(refusal('organization.last_owner'));
    await settled();
  });

  it('hands the answer over and stays held until the caller decides what comes next', async () => {
    const onDone = vi.fn();
    const send = vi.fn().mockResolvedValue({ token: 'x' });
    const { email } = await open({ send, onDone });
    email.value = 'lia@example.test';

    form().requestSubmit();
    await settled();

    expect(send.mock.calls[0][0].get('email')).toBe('lia@example.test');
    expect(onDone).toHaveBeenCalledTimes(1);
    const [answer, controls] = onDone.mock.calls[0];
    expect(answer).toEqual({ token: 'x' });
    expect(controls.submit.textContent).toContain('Criar convite');
    // Still held: what comes next (the link, a navigation) is the caller's to show.
    expect(closeButton().hidden).toBe(true);
    expect(cancel().disabled).toBe(true);
    escape();
    await settled();
    expect(modal().classList.contains('show')).toBe(true);

    controls.dialog.close();
    await gone();
  });

  it('releases the dialog on a refusal, says why and keeps what was typed', async () => {
    const { email, onDone } = await open({
      send: () => Promise.reject(refusal('organization.last_owner')),
    });
    email.value = 'lia@example.test';

    form().requestSubmit();
    await settled();

    expect(closeButton().hidden).toBe(false);
    expect(cancel().disabled).toBe(false);
    expect(formError().textContent).toContain('A organização precisa de uma pessoa proprietária');
    expect(email.value).toBe('lia@example.test');
    expect(onDone).not.toHaveBeenCalled();
  });

  it.each([
    ['a refusal', () => refusal('organization.last_owner')],
    ['an answer that never arrived', () => networkError({ write: true })],
  ])('reads the lists again once it closes after %s', async (_, failure) => {
    const { page } = await open({ send: () => Promise.reject(failure()) });

    form().requestSubmit();
    await settled();
    // Never under the dialog: the redraw would remove the control the focus returns to.
    expect(page.refresh).not.toHaveBeenCalled();

    cancel().click();
    await gone();
    await settled();
    expect(page.refresh).toHaveBeenCalledTimes(1);
  });

  it('reads the lists again once it closes after a change that was made', async () => {
    const { page } = await open({
      send: () => Promise.resolve('ADMIN'),
      onDone: (_, { dialog }) => dialog.close(),
    });

    form().requestSubmit();
    await gone();
    await settled();

    expect(page.refresh).toHaveBeenCalledTimes(1);
  });

  it('reads nothing again when it is closed without anything having been sent', async () => {
    const send = vi.fn();
    const { page } = await open({ send, validate: () => ({ email: 'Informe um e-mail.' }) });

    form().requestSubmit();
    await settled();
    cancel().click();
    await gone();
    await settled();

    expect(send).not.toHaveBeenCalled();
    expect(page.refresh).not.toHaveBeenCalled();
  });

  /** A session that ended changed nothing, and nothing can be read without one. */
  it('reads nothing again after a session that ended, which the page already announced', async () => {
    const lost = new ApiError({ status: 401, code: 'auth.session_expired', write: true });
    lost.sessionLossAnnounced = true;
    const { page } = await open({ send: () => Promise.reject(lost) });

    form().requestSubmit();
    await settled();

    // Released, and silent: the notice of the page says it.
    expect(cancel().disabled).toBe(false);
    expect(formError()).toBeNull();

    cancel().click();
    await gone();
    await settled();
    expect(page.refresh).not.toHaveBeenCalled();
  });

  it('is released, and reads nothing again, when the request was cancelled', async () => {
    const { page } = await open({ send: () => Promise.reject(cancellation()) });

    form().requestSubmit();
    await settled();

    expect(cancel().disabled).toBe(false);
    expect(page.leavesPage).not.toHaveBeenCalled();
    cancel().click();
    await gone();
    await settled();
    expect(page.refresh).not.toHaveBeenCalled();
  });

  /**
   * The page has already drawn the state that replaces the lists: the dialog closes and adds
   * nothing, neither an error on its way out nor a read of an organization that was left.
   */
  it('closes without a word when the page took the refusal over', async () => {
    const page = pageStub();
    const failure = refusal('tenant.suspended', 403);
    page.leavesPage.mockReturnValue(true);
    const errors = [];
    const { onDone } = await open({ send: () => Promise.reject(failure), page });
    new MutationObserver(() => {
      if (formError()) {
        errors.push(formError().textContent);
      }
    }).observe(modal(), { childList: true, subtree: true });

    form().requestSubmit();
    await gone();
    await settled();

    expect(page.leavesPage).toHaveBeenCalledWith(failure);
    expect(errors).toEqual([]);
    expect(onDone).not.toHaveBeenCalled();
    expect(page.refresh).not.toHaveBeenCalled();
  });
});
