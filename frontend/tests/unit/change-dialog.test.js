/**
 * As duas maneiras de uma tela pedir uma alteração à API: a ordem em que o botão de uma lista é
 * liberado e uma falha é informada, e o diálogo de uma alteração feita por formulário.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { attempt, openChangeDialog } from '../../src/shared/components/change-dialog.js';
import { openDialog } from '../../src/shared/components/dialog.js';
import { cancellation } from '../../src/shared/utils/cancellation.js';
import { el } from '../../src/shared/utils/dom.js';

afterEach(() => {
  document.body.replaceChildren();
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
   * A ordem que preserva o foco do teclado: informar redesenha a lista e remove o botão, então ele
   * precisa já estar liberado, com o foco de volta nele, quando isso roda.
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

describe('openDialog', () => {
  it('takes no more input from the moment it is closed, before it has left the screen', async () => {
    const field = el('input', { attrs: { name: 'title' } });
    const dialog = openDialog({ title: 'Nova tarefa', content: [field] });
    await vi.waitFor(() => expect(document.activeElement).toBe(field));

    dialog.close();

    // Na hora, e não na próxima pintura, que é quando um navegador tira o foco de um elemento
    // inerte: um Enter pressionado antes disso ainda enviaria o formulário.
    expect(dialog.element.isConnected).toBe(true);
    expect(dialog.element.inert).toBe(true);
    expect(document.activeElement).toBe(document.body);
    await dialog.closed;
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
  /** Deixa rodar o que se segue a um envio terminado. */
  const settled = () => new Promise((resolve) => setTimeout(resolve, 0));
  const gone = () => vi.waitFor(() => expect(document.querySelector('.modal')).toBeNull());

  /** Uma promessa que o teste resolve, no lugar de uma requisição em andamento. */
  function deferred() {
    let resolve;
    let reject;
    const promise = new Promise((onResolve, onReject) => {
      resolve = onResolve;
      reject = onReject;
    });
    return { promise, resolve, reject };
  }

  /** O que o diálogo pede à página, registrado. */
  const pageStub = () => ({
    refresh: vi.fn(),
    reportFailure: vi.fn(),
    leavesPage: vi.fn(() => false),
  });

  /** Abre o diálogo sobre uma página de teste e espera até ele poder ser operado. */
  async function open({
    send,
    onDone = vi.fn(),
    page = pageStub(),
    validate,
    pageIsStale,
    findOutcome,
    unknownOutcome,
  } = {}) {
    const email = /** @type {HTMLInputElement} */ (
      el('input', { attrs: { type: 'text', name: 'email', id: 'email' } })
    );
    openChangeDialog({
      page,
      title: 'Convidar pessoa',
      fields: [el('label', { text: 'E-mail', attrs: { for: 'email' } }), email],
      submitLabel: 'Criar convite',
      pageIsStale,
      initialFocus: email,
      send,
      findOutcome,
      unknownOutcome,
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
   * A resposta aparece no diálogo e em mais nenhum lugar, e a alteração não pode ser desfeita no
   * caminho: um diálogo fechado nesse meio tempo levaria a resposta junto.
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
    // Ainda preso: o que vem depois (o link, uma navegação) é de quem abriu mostrar.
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
    // Nunca embaixo do diálogo: o redesenho removeria o controle para onde o foco volta.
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

  it('reads a page already known to be old once, whatever happened in the dialog', async () => {
    const left = await open({ send: vi.fn(), pageIsStale: true });
    cancel().click();
    await gone();
    await settled();
    expect(left.page.refresh).toHaveBeenCalledTimes(1);

    const refused = await open({
      send: () => Promise.reject(refusal('organization.last_owner')),
      pageIsStale: true,
    });
    form().requestSubmit();
    await vi.waitFor(() => expect(formError()).not.toBeNull());
    cancel().click();
    await gone();
    await settled();
    expect(refused.page.refresh).toHaveBeenCalledTimes(1);
  });

  /** Uma sessão que terminou não alterou nada, e nada pode ser lido sem uma. */
  it('reads nothing again after a session that ended, which the page already announced', async () => {
    const lost = new ApiError({ status: 401, code: 'auth.session_expired', write: true });
    lost.sessionLossAnnounced = true;
    const { page } = await open({ send: () => Promise.reject(lost) });

    form().requestSubmit();
    await settled();

    // Liberado, e em silêncio: quem diz é o aviso da página.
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
   * A página já desenhou o estado que substitui as listas: o diálogo fecha e não acrescenta nada,
   * nem um erro na saída nem uma leitura de uma organização que ficou para trás.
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

  /**
   * Um envio sem confirmação pode ter sido gravado. A regra em teste é uma: o diálogo lê o estado
   * real e nunca envia a alteração outra vez.
   */
  describe('when it is not known whether the change was made', () => {
    const lost = () => networkError({ write: true });
    const TITLE = 'Não foi possível confirmar o resultado da operação';
    const again = () =>
      /** @type {HTMLButtonElement} */ (
        [...modal().querySelectorAll('button')].find(
          (node) => node.textContent === 'Verificar de novo',
        )
      );

    it('asks for the real state once, with what was sent, and sends nothing again', async () => {
      const send = vi.fn(() => Promise.reject(lost()));
      const findOutcome = vi.fn(() =>
        Promise.resolve({
          finding: { title: 'O convite foi criado', message: 'O link não chegou até aqui.' },
        }),
      );
      const { email, onDone } = await open({ send, findOutcome });
      email.value = 'lia@example.test';

      form().requestSubmit();
      await settled();

      expect(findOutcome).toHaveBeenCalledTimes(1);
      expect(findOutcome.mock.calls[0][0].get('email')).toBe('lia@example.test');
      expect(formError().textContent).toContain('O convite foi criado');
      expect(formError().textContent).toContain('O link não chegou até aqui.');
      expect(send).toHaveBeenCalledTimes(1);
      expect(onDone).not.toHaveBeenCalled();
      // O que foi digitado continua no campo, e o diálogo pode ser deixado.
      expect(email.value).toBe('lia@example.test');
      expect(cancel().disabled).toBe(false);
    });

    it('goes on as after a success when the state shows that the change was made', async () => {
      const send = vi.fn(() => Promise.reject(lost()));
      const { onDone } = await open({
        send,
        findOutcome: () => Promise.resolve({ answer: 'MEMBER' }),
      });

      form().requestSubmit();
      await settled();

      expect(onDone).toHaveBeenCalledTimes(1);
      expect(onDone.mock.calls[0][0]).toBe('MEMBER');
      expect(formError()).toBeNull();
      expect(send).toHaveBeenCalledTimes(1);
      onDone.mock.calls[0][1].dialog.close();
      await gone();
    });

    it('stays held while the state is being read', async () => {
      const reading = deferred();
      await open({ send: () => Promise.reject(lost()), findOutcome: () => reading.promise });

      form().requestSubmit();
      await settled();

      expect(cancel().disabled).toBe(true);
      expect(closeButton().hidden).toBe(true);
      reading.resolve({ finding: null });
      await settled();
      expect(cancel().disabled).toBe(false);
    });

    it.each([
      ['found nothing to say', () => Promise.resolve({ finding: null })],
      ['failed', () => Promise.reject(networkError())],
      [
        'met a session that ended, which says nothing about the change',
        () => {
          const ended = new ApiError({ status: 401, code: 'auth.session_expired' });
          ended.sessionLossAnnounced = true;
          return Promise.reject(ended);
        },
      ],
    ])('says what the screen knows to do when the read %s', async (_, findOutcome) => {
      await open({
        send: () => Promise.reject(lost()),
        findOutcome,
        unknownOutcome: { title: TITLE, message: 'Salvar de novo é seguro.' },
      });

      form().requestSubmit();
      await settled();

      expect(formError().textContent).toContain(TITLE);
      expect(formError().textContent).toContain('Salvar de novo é seguro.');
    });

    it('says the general text when the screen has none of its own', async () => {
      await open({ send: () => Promise.reject(lost()), findOutcome: () => Promise.reject(lost()) });

      form().requestSubmit();
      await settled();

      expect(formError().textContent).toContain('pode ter sido salva ou não');
    });

    it('offers to read the state again, and goes on when it then shows the change', async () => {
      const send = vi.fn(() => Promise.reject(lost()));
      const findOutcome = vi
        .fn()
        .mockRejectedValueOnce(networkError())
        .mockResolvedValueOnce({ finding: { title: 'Ainda não aparece', message: 'Aguarde.' } })
        .mockResolvedValueOnce({ answer: 'MEMBER' });
      const { email, onDone } = await open({ send, findOutcome });
      email.value = 'lia@example.test';
      form().requestSubmit();
      await settled();

      // O que a consulta procura é o que foi enviado, e não o que está no campo agora.
      email.value = 'outra@example.test';
      again().click();
      expect(cancel().disabled).toBe(true);
      // Nada pode ser enviado enquanto a consulta não termina.
      expect(form().querySelector('[type="submit"]').disabled).toBe(true);
      await settled();
      expect(findOutcome.mock.calls[1][0].get('email')).toBe('lia@example.test');
      expect(formError().textContent).toContain('Ainda não aparece');
      expect(form().querySelector('[type="submit"]').disabled).toBe(false);
      expect(cancel().disabled).toBe(false);

      again().click();
      await settled();
      expect(onDone).toHaveBeenCalledTimes(1);
      expect(onDone.mock.calls[0][0]).toBe('MEMBER');
      expect(formError()).toBeNull();
      expect(send).toHaveBeenCalledTimes(1);
      onDone.mock.calls[0][1].dialog.close();
      await gone();
    });

    it('shows the support code of the request without an answer, also after another reading', async () => {
      const unknown = new ApiError({
        status: 500,
        code: 'platform.outcome_unknown',
        correlationId: 'suporte-0001',
        write: true,
      });
      await open({
        send: () => Promise.reject(unknown),
        findOutcome: () => Promise.resolve({ finding: null }),
      });

      form().requestSubmit();
      await settled();
      expect(formError().textContent).toContain('suporte-0001');

      again().click();
      await settled();
      expect(formError().textContent).toContain('suporte-0001');
    });

    it('does not repeat what an earlier read showed when the next one fails', async () => {
      const findOutcome = vi
        .fn()
        .mockResolvedValueOnce({ finding: { title: 'Ainda não aparece', message: 'Aguarde.' } })
        .mockRejectedValueOnce(networkError());
      await open({
        send: () => Promise.reject(lost()),
        findOutcome,
        unknownOutcome: { title: TITLE, message: 'Salvar de novo é seguro.' },
      });
      form().requestSubmit();
      await settled();
      expect(formError().textContent).toContain('Ainda não aparece');

      again().click();
      await settled();

      // A leitura de antes já não descreve o agora: sem uma nova, só resta o que a operação sabe.
      expect(formError().textContent).not.toContain('Ainda não aparece');
      expect(formError().textContent).toContain('Salvar de novo é seguro.');
    });

    it('is released, and still in doubt, when the verification is cancelled', async () => {
      const findOutcome = vi
        .fn()
        .mockRejectedValueOnce(networkError())
        .mockRejectedValueOnce(cancellation());
      const { onDone } = await open({ send: () => Promise.reject(lost()), findOutcome });
      form().requestSubmit();
      await settled();

      again().click();
      expect(cancel().disabled).toBe(true);
      await settled();

      expect(cancel().disabled).toBe(false);
      expect(form().querySelector('[type="submit"]').disabled).toBe(false);
      expect(formError().textContent).toContain(TITLE);
      expect(onDone).not.toHaveBeenCalled();
    });

    describe('and the person sends again', () => {
      const FOUND = { title: 'Ainda não aparece', message: 'Aguarde.' };

      it('reads the state again after a refusal, which can be the effect of the first', async () => {
        const send = vi
          .fn()
          .mockRejectedValueOnce(lost())
          .mockRejectedValueOnce(refusal('organization.last_owner'));
        const findOutcome = vi
          .fn()
          .mockResolvedValueOnce({ finding: null })
          .mockResolvedValueOnce({ answer: 'MEMBER' });
        const { email, onDone } = await open({ send, findOutcome });
        email.value = 'lia@example.test';
        form().requestSubmit();
        await settled();

        email.value = 'outra@example.test';
        form().requestSubmit();
        await settled();

        // O que se procura continua a ser o que ficou em dúvida: o segundo pedido foi respondido.
        expect(findOutcome.mock.calls[1][0].get('email')).toBe('lia@example.test');
        expect(onDone).toHaveBeenCalledTimes(1);
        expect(onDone.mock.calls[0][0]).toBe('MEMBER');
        expect(send).toHaveBeenCalledTimes(2);
        onDone.mock.calls[0][1].dialog.close();
        await gone();
      });

      it('keeps the doubt, with the refusal beside it, when nothing was proved', async () => {
        const send = vi
          .fn()
          .mockRejectedValueOnce(lost())
          .mockRejectedValueOnce(refusal('organization.last_owner'));
        const findOutcome = vi.fn(() => Promise.resolve({ finding: FOUND }));
        const { onDone } = await open({ send, findOutcome });
        form().requestSubmit();
        await settled();

        form().requestSubmit();
        await settled();

        expect(formError().textContent).toContain(FOUND.title);
        expect(formError().textContent).toContain(
          'Motivo: A organização precisa de uma pessoa proprietária.',
        );
        expect(again()).toBeDefined();
        expect(onDone).not.toHaveBeenCalled();
      });

      it('keeps the doubt, and reads nothing, when the session ended', async () => {
        const ended = refusal('auth.session_expired', 401);
        ended.sessionLossAnnounced = true;
        const send = vi.fn().mockRejectedValueOnce(lost()).mockRejectedValueOnce(ended);
        const findOutcome = vi.fn(() => Promise.resolve({ finding: FOUND }));
        await open({ send, findOutcome });
        form().requestSubmit();
        await settled();

        form().requestSubmit();
        await settled();

        expect(findOutcome).toHaveBeenCalledTimes(1);
        expect(formError().textContent).toContain(FOUND.title);
        expect(cancel().disabled).toBe(false);
      });

      it('tells the checks and the request about the doubt, and only then', async () => {
        const failure = lost();
        const send = vi.fn(() => Promise.reject(failure));
        const validate = vi.fn(() => ({}));
        await open({ send, validate, findOutcome: () => Promise.resolve({ finding: null }) });

        form().requestSubmit();
        await settled();
        form().requestSubmit();
        await settled();

        expect(validate.mock.calls.map(([, { inDoubt }]) => inDoubt)).toEqual([false, true]);
        expect(send.mock.calls.map(([, { doubt }]) => doubt)).toEqual([null, failure]);
      });
    });

    it('offers no second reading when the change has no state to be read', async () => {
      await open({ send: () => Promise.reject(lost()) });

      form().requestSubmit();
      await settled();

      expect(formError().textContent).toContain(TITLE);
      expect(again()).toBeUndefined();
    });

    it.each([['at first'], ['when asked again']])(
      'closes without a word when the read, %s, ends what the page can show',
      async (when) => {
        const page = pageStub();
        const suspended = new ApiError({ status: 403, code: 'tenant.suspended' });
        page.leavesPage.mockImplementation((error) => error === suspended);
        const findOutcome = vi.fn(() => Promise.reject(suspended));
        if (when !== 'at first') {
          findOutcome.mockRejectedValueOnce(networkError());
        }
        const { onDone } = await open({ send: () => Promise.reject(lost()), findOutcome, page });

        form().requestSubmit();
        await settled();
        if (when !== 'at first') {
          again().click();
        }
        await gone();
        await settled();

        expect(page.leavesPage).toHaveBeenCalledWith(suspended);
        expect(onDone).not.toHaveBeenCalled();
      },
    );

    it('stops waiting for a read that hangs', async () => {
      let limit;
      await open({
        send: () => Promise.reject(lost()),
        findOutcome: (_, { signal }) => {
          limit = signal;
          return new Promise((_resolve, reject) => {
            signal.addEventListener('abort', () => reject(signal.reason));
          });
        },
      });
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
      try {
        form().requestSubmit();
        await vi.advanceTimersByTimeAsync(9_000);
        expect(limit.aborted).toBe(false);
        await vi.advanceTimersByTimeAsync(2_000);
      } finally {
        vi.useRealTimers();
      }
      await settled();

      expect(limit.aborted).toBe(true);
      expect(formError().textContent).toContain(TITLE);
      expect(cancel().disabled).toBe(false);
    });

    it.each([
      ['a refusal', () => refusal('organization.last_owner')],
      [
        'an unavailability that changed nothing',
        () => new ApiError({ status: 503, code: 'platform.dependency_unavailable', write: true }),
      ],
    ])('reads nothing after %s: the result is known', async (_, failure) => {
      const findOutcome = vi.fn();
      await open({ send: () => Promise.reject(failure()), findOutcome });

      form().requestSubmit();
      await settled();

      expect(findOutcome).not.toHaveBeenCalled();
      expect(formError().textContent).not.toContain(TITLE);
      expect(again()).toBeUndefined();
    });
  });
});
