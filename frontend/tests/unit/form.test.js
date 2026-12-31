/**
 * Comportamento de um formulário que envia uma alteração: um envio por vez, erros mostrados onde
 * são corrigidos, e nada do que a pessoa digitou perdido por uma falha.
 */
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, networkError } from '../../src/shared/api/problem.js';
import { bindForm } from '../../src/shared/components/form.js';
import { cancellation } from '../../src/shared/utils/cancellation.js';
import { el } from '../../src/shared/utils/dom.js';

/** Texto que só a API poderia ter escrito; o formulário nunca pode mostrá-lo. */
const INTERNAL = 'ERROR: duplicate key value violates unique constraint "projects_pkey"';

afterEach(() => {
  document.body.replaceChildren();
});

/**
 * Um formulário como os do produto: um campo com rótulo e texto de ajuda, um segundo campo, um
 * grupo de botões de opção e um botão de envio.
 */
function projectForm() {
  const name = el('input', {
    className: 'form-control',
    attrs: { id: 'name', name: 'name', type: 'text', 'aria-describedby': 'name-help' },
  });
  const description = el('textarea', {
    className: 'form-control',
    attrs: { id: 'description', name: 'description' },
  });
  const submitButton = el('button', {
    className: 'btn btn-primary',
    text: 'Criar projeto',
    attrs: { type: 'submit' },
  });
  const form = el('form', { attrs: { novalidate: true } }, [
    el('div', {}, [
      el('label', { text: 'Nome', attrs: { for: 'name' } }),
      name,
      el('div', { text: 'Como o projeto aparece nas listas.', attrs: { id: 'name-help' } }),
    ]),
    el('div', {}, [el('label', { text: 'Descrição', attrs: { for: 'description' } }), description]),
    el('fieldset', {}, [
      el('input', { attrs: { type: 'radio', name: 'visibility', value: 'team', checked: true } }),
      el('input', { attrs: { type: 'radio', name: 'visibility', value: 'private' } }),
    ]),
    submitButton,
  ]);
  document.body.append(form);
  return { form, name, description, submitButton };
}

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

/** Deixa rodar o que se segue a um envio terminado. */
const settled = () => new Promise((resolve) => setTimeout(resolve, 0));

const validationError = (details) =>
  new ApiError({ status: 400, code: 'request.validation_failed', detail: INTERNAL, details });

/**
 * Um `401` que o cliente HTTP já entregou a quem acompanha a sessão da página
 * (session-recovery.js).
 */
function announcedSessionLoss() {
  const error = new ApiError({ status: 401, code: 'auth.session_expired' });
  error.sessionLossAnnounced = true;
  return error;
}

describe('submitting', () => {
  it('sends the fields as they are when the form is submitted', async () => {
    const { form, name, description } = projectForm();
    const submit = vi.fn().mockResolvedValue({ id: 'p-1' });
    const onSuccess = vi.fn();
    bindForm(form, { submit, onSuccess });
    name.value = 'Atlas';
    description.value = 'Migração';

    form.requestSubmit();
    await settled();

    const values = submit.mock.calls[0][0];
    expect(Object.fromEntries(values)).toEqual({
      name: 'Atlas',
      description: 'Migração',
      visibility: 'team',
    });
    expect(onSuccess).toHaveBeenCalledWith({ id: 'p-1' });
  });

  it('keeps the browser from sending the form itself', () => {
    const { form } = projectForm();
    bindForm(form, { submit: vi.fn().mockResolvedValue(null) });
    const event = new Event('submit', { cancelable: true, bubbles: true });

    form.dispatchEvent(event);

    expect(event.defaultPrevented).toBe(true);
  });

  it('ignores a second submission while the first is in flight', async () => {
    const { form, submitButton } = projectForm();
    const request = deferred();
    const submit = vi.fn(() => request.promise);
    bindForm(form, { submit });

    form.requestSubmit();
    // Um clique duplo, e o Enter pressionado de novo em um campo, antes da primeira resposta.
    form.requestSubmit();
    form.dispatchEvent(new Event('submit', { cancelable: true, bubbles: true }));

    expect(submit).toHaveBeenCalledTimes(1);
    expect(submitButton.disabled).toBe(true);
    expect(submitButton.getAttribute('aria-busy')).toBe('true');

    request.resolve(null);
    await settled();
    expect(submitButton.disabled).toBe(false);
    expect(submitButton.hasAttribute('aria-busy')).toBe(false);
  });

  it('accepts a new submission once the first one settled', async () => {
    const { form } = projectForm();
    const submit = vi.fn().mockResolvedValue(null);
    bindForm(form, { submit });

    form.requestSubmit();
    await settled();
    form.requestSubmit();
    await settled();

    expect(submit).toHaveBeenCalledTimes(2);
  });

  it('releases the button after a failure, keeping what the person typed', async () => {
    const { form, name, submitButton } = projectForm();
    bindForm(form, { submit: vi.fn().mockRejectedValue(networkError({ write: true })) });
    name.value = 'Atlas';

    form.requestSubmit();
    await settled();

    expect(submitButton.disabled).toBe(false);
    expect(name.value).toBe('Atlas');
  });

  it('does not report a success when the request failed', async () => {
    const { form } = projectForm();
    const onSuccess = vi.fn();
    bindForm(form, {
      submit: vi.fn().mockRejectedValue(new ApiError({ status: 409, code: 'project.archived' })),
      onSuccess,
    });

    form.requestSubmit();
    await settled();

    expect(onSuccess).not.toHaveBeenCalled();
  });

  it('marks as busy a submit button placed outside the form, as dialogs do', async () => {
    const { form, submitButton } = projectForm();
    submitButton.remove();
    form.id = 'project-form';
    const outside = el('button', {
      text: 'Salvar',
      attrs: { type: 'submit', form: 'project-form' },
    });
    document.body.append(outside);
    const request = deferred();
    bindForm(form, { submit: () => request.promise });

    outside.click();

    expect(outside.getAttribute('aria-busy')).toBe('true');
    request.resolve(null);
    await settled();
    expect(outside.hasAttribute('aria-busy')).toBe(false);
  });
});

describe('a refusal that names fields', () => {
  it('marks each field, ties the message to it and focuses the first', async () => {
    const { form, name, description } = projectForm();
    bindForm(form, {
      submit: vi.fn().mockRejectedValue(
        validationError([
          { field: 'name', code: 'NotNull', message: 'must not be null' },
          { field: 'description', code: 'Size', message: 'size must be between 0 and 2000' },
        ]),
      ),
    });

    form.requestSubmit();
    await settled();

    expect(name.getAttribute('aria-invalid')).toBe('true');
    expect(name.classList.contains('is-invalid')).toBe(true);
    const [help, feedback] = name.getAttribute('aria-describedby').split(' ');
    // O texto de ajuda que o campo já tinha continua a descrevê-lo.
    expect(help).toBe('name-help');
    expect(document.getElementById(feedback).textContent).toBe('Preencha este campo.');
    expect(document.getElementById(feedback).className).toBe('invalid-feedback');
    expect(description.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(name);
    // Nada sobre o formulário inteiro: os campos dizem tudo.
    expect(form.querySelector('[role="alert"]')).toBeNull();
  });

  it('never shows the text or the value the API sent', async () => {
    // Um valor que nada mais na página contém, para a ausência dele poder ser afirmada.
    const refused = 'valor-recusado-7f3a';
    const { form } = projectForm();
    bindForm(form, {
      submit: vi.fn().mockRejectedValue(
        validationError([
          { field: 'name', code: 'Size', message: INTERNAL, rejectedValue: refused },
          // Também para um campo que este formulário não tem, cuja recusa vai para cima dos campos.
          { field: 'ownerId', code: 'NotNull', message: INTERNAL, rejectedValue: refused },
        ]),
      ),
    });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"]')).not.toBeNull();
    expect(document.body.textContent).not.toContain('duplicate key');
    expect(document.body.textContent).not.toContain(refused);
    expect(document.body.innerHTML).not.toContain(refused);
  });

  it('uses the texts of the screen for a field and for a code about one field', async () => {
    const { form, name } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(new ApiError({ status: 400, code: 'project.invalid_name' })),
      fieldsByCode: {
        'project.invalid_name': { field: 'name', message: 'Use de 1 a 150 caracteres.' },
      },
    });

    form.requestSubmit();
    await settled();

    const feedback = name.getAttribute('aria-describedby').split(' ').at(-1);
    expect(document.getElementById(feedback).textContent).toBe('Use de 1 a 150 caracteres.');
  });

  it('removes the message of a field as soon as the person changes it', async () => {
    const { form, name, description } = projectForm();
    bindForm(form, {
      submit: vi.fn().mockRejectedValue(
        validationError([
          { field: 'name', code: 'NotNull', message: 'x' },
          { field: 'description', code: 'Size', message: 'y' },
        ]),
      ),
    });
    form.requestSubmit();
    await settled();

    name.value = 'Atlas';
    name.dispatchEvent(new Event('input', { bubbles: true }));

    expect(name.hasAttribute('aria-invalid')).toBe(false);
    expect(name.classList.contains('is-invalid')).toBe(false);
    expect(name.getAttribute('aria-describedby')).toBe('name-help');
    expect(form.querySelectorAll('.invalid-feedback')).toHaveLength(1);
    // O outro campo não foi tocado e continua errado.
    expect(description.getAttribute('aria-invalid')).toBe('true');
  });

  it('removes `aria-describedby` from a field that had no help text', async () => {
    const { form, description } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(validationError([{ field: 'description', code: 'Size', message: 'y' }])),
    });
    form.requestSubmit();
    await settled();

    description.dispatchEvent(new Event('input', { bubbles: true }));

    expect(description.hasAttribute('aria-describedby')).toBe(false);
  });

  it('does not stack messages when the same field is refused twice', async () => {
    const { form } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(validationError([{ field: 'name', code: 'NotNull', message: 'x' }])),
    });

    form.requestSubmit();
    await settled();
    form.requestSubmit();
    await settled();

    expect(form.querySelectorAll('.invalid-feedback')).toHaveLength(1);
  });

  it('marks the first button of a group of radio buttons', async () => {
    const { form } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(
          validationError([{ field: 'visibility', code: 'typeMismatch', message: 'x' }]),
        ),
    });

    form.requestSubmit();
    await settled();

    const [first, second] = form.querySelectorAll('input[type="radio"]');
    expect(first.getAttribute('aria-invalid')).toBe('true');
    expect(second.hasAttribute('aria-invalid')).toBe(false);
  });

  it('falls back to the message of the form when a refused field is not on screen', async () => {
    // Uma mensagem ligada a nada seria uma mensagem que ninguém lê.
    const { form } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(validationError([{ field: 'ownerId', code: 'NotNull', message: 'x' }])),
    });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"]').textContent).toContain(
      'Revise os dados informados',
    );
  });
});

describe('a refusal about the form as a whole', () => {
  it('is announced above the fields and receives the focus', async () => {
    const { form } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(
          new ApiError({ status: 409, code: 'entitlements.quota_exceeded', detail: INTERNAL }),
        ),
      messages: {
        'entitlements.quota_exceeded': {
          title: 'Limite de projetos atingido',
          message: 'Arquive um projeto para liberar espaço.',
        },
      },
    });

    form.requestSubmit();
    await settled();

    const alert = form.querySelector('[role="alert"]');
    expect(form.firstElementChild).toBe(alert);
    expect(alert.textContent).toContain('Limite de projetos atingido');
    expect(alert.textContent).toContain('Arquive um projeto para liberar espaço.');
    expect(alert.textContent).not.toContain('duplicate key');
    expect(document.activeElement).toBe(alert);
  });

  it('shows the support code of a failure of the service', async () => {
    const { form } = projectForm();
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(
          new ApiError({ status: 500, code: 'platform.internal_error', correlationId: 'c-9' }),
        ),
    });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"] .nx-code').textContent).toBe('c-9');
  });

  it('tells the person to check before repeating a change without a verdict', async () => {
    const { form } = projectForm();
    bindForm(form, { submit: vi.fn().mockRejectedValue(networkError({ write: true })) });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"]').textContent).toContain(
      'Não foi possível confirmar o resultado da operação',
    );
  });

  it('uses the text the screen has for a change without a verdict, asked at that moment', async () => {
    const { form } = projectForm();
    let text = null;
    bindForm(form, {
      standingDoubt: () => text,
      submit: vi.fn(() => {
        text = { title: 'O convite foi criado', message: 'O link não chegou até aqui.' };
        return Promise.reject(networkError({ write: true }));
      }),
    });

    form.requestSubmit();
    await settled();

    const alert = form.querySelector('[role="alert"]');
    expect(alert.textContent).toContain('O convite foi criado');
    expect(alert.textContent).toContain('O link não chegou até aqui.');
  });

  it('shows a message with an action, and hands the button over when it is used', async () => {
    const { form } = projectForm();
    const submit = vi.fn();
    const run = vi.fn();
    const { showError } = bindForm(form, { submit });

    showError({
      title: 'Ainda sem confirmação',
      message: 'Confira.',
      action: { label: 'Verificar de novo', run },
    });
    const button = form.querySelector('[role="alert"] button');
    expect(button.textContent).toBe('Verificar de novo');
    button.click();
    await settled();

    expect(run).toHaveBeenCalledExactlyOnceWith(button);
    // O botão da mensagem nunca envia o formulário.
    expect(submit).not.toHaveBeenCalled();
  });

  it('is replaced, not repeated, by the next failure and removed by the next attempt', async () => {
    const { form } = projectForm();
    const submit = vi
      .fn()
      .mockRejectedValueOnce(new ApiError({ status: 503, code: 'platform.dependency_unavailable' }))
      .mockRejectedValueOnce(new ApiError({ status: 409, code: 'project.archived' }))
      .mockResolvedValueOnce(null);
    bindForm(form, { submit });

    form.requestSubmit();
    await settled();
    form.requestSubmit();
    await settled();
    expect(form.querySelectorAll('[role="alert"]')).toHaveLength(1);
    expect(form.querySelector('[role="alert"]').textContent).toContain(
      'A ação não pôde ser concluída',
    );

    form.requestSubmit();
    await settled();
    expect(form.querySelector('[role="alert"]')).toBeNull();
  });

  it.each([
    ['a session that ended and that the page is announcing', announcedSessionLoss()],
    ['a submission that was cancelled', cancellation('The dialog was closed')],
  ])('says nothing about %s', async (_case, error) => {
    const { form, submitButton } = projectForm();
    bindForm(form, { submit: vi.fn().mockRejectedValue(error) });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"]')).toBeNull();
    expect(form.querySelector('.is-invalid')).toBeNull();
    expect(submitButton.disabled).toBe(false);
  });

  it('says that the session ended on a page where nobody else will', async () => {
    // Ninguém foi avisado (http-client.js deixa o erro sem marca): o silêncio aqui seria um botão
    // que não faz nada.
    const { form, name } = projectForm();
    name.value = 'Atlas';
    bindForm(form, {
      submit: vi
        .fn()
        .mockRejectedValue(new ApiError({ status: 401, code: 'auth.session_expired' })),
    });

    form.requestSubmit();
    await settled();

    expect(form.querySelector('[role="alert"]').textContent).toContain('Sua sessão terminou');
    expect(name.value).toBe('Atlas');
  });
});

describe('a submission still in doubt', () => {
  const DOUBT = {
    title: 'Não sabemos se foi salvo',
    message: 'Pode ter sido, ou não.',
    supportCode: 'suporte-0001',
  };
  const message = (form) => form.querySelector('.nx-alert');

  /**
   * Um formulário com um envio cuja resposta se perdeu, já com a mensagem na tela.
   *
   * @param {() => Promise<unknown>} next o que acontece com o envio seguinte
   * @param {object} [options] outras opções do formulário
   */
  async function inDoubt(next, options = {}) {
    const built = projectForm();
    let doubt = null;
    const submit = vi
      .fn()
      .mockImplementationOnce(() => {
        doubt = DOUBT;
        return Promise.reject(networkError({ write: true }));
      })
      .mockImplementationOnce(next);
    bindForm(built.form, { submit, standingDoubt: () => doubt, ...options });
    built.form.requestSubmit();
    await settled();
    expect(message(built.form).textContent).toContain(DOUBT.title);
    return { ...built, submit };
  }

  it('is still what is said when the next submission is refused, which speaks of itself', async () => {
    const { form } = await inDoubt(
      () =>
        Promise.reject(
          new ApiError({ status: 503, code: 'project.x', correlationId: 'suporte-0002' }),
        ),
      { messages: { 'project.x': { title: 'Limite atingido', message: 'Nada foi criado.' } } },
    );

    form.requestSubmit();
    await settled();

    expect(message(form).textContent).toContain(DOUBT.title);
    expect(message(form).textContent).toContain(
      'O novo pedido não foi aceito. Motivo: Limite atingido.',
    );
    // O texto da recusa fala de um pedido só; aqui há dois, e o primeiro pode ter sido gravado.
    expect(message(form).textContent).not.toContain('Nada foi criado');
    // Quem procura no servidor precisa do pedido sem resposta, e não do que foi respondido.
    expect(message(form).textContent).toContain('suporte-0001');
    expect(message(form).textContent).not.toContain('suporte-0002');
    expect(document.activeElement).toBe(message(form));
  });

  it('stays on screen, with the focus on the field, when the next one is refused by a field', async () => {
    const { form, name } = await inDoubt(() =>
      Promise.reject(validationError([{ field: 'name', code: 'Size' }])),
    );

    form.requestSubmit();
    await settled();

    expect(message(form).textContent).toContain(DOUBT.title);
    expect(name.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(name);
  });

  it('stays on screen when a check made before sending stops the next one', async () => {
    let problems = {};
    const { form, name, submit } = await inDoubt(() => Promise.resolve(), {
      validate: () => problems,
    });

    problems = { name: 'Escreva um nome.' };
    form.requestSubmit();
    await settled();
    expect(message(form).textContent).toContain(DOUBT.title);
    expect(document.activeElement).toBe(name);

    problems = { unchanged: 'Mude ao menos um campo.' };
    form.requestSubmit();
    await settled();
    expect(message(form).textContent).toContain(DOUBT.title);
    expect(message(form).textContent).toContain('Mude ao menos um campo.');
    expect(form.querySelectorAll('.nx-alert')).toHaveLength(1);
    expect(submit).toHaveBeenCalledTimes(1);
  });

  it.each([
    ['is cancelled', () => cancellation()],
    ['finds that the session ended, which the page announces', () => announcedSessionLoss()],
  ])('comes back without taking the focus when the next one %s', async (_, failure) => {
    const { form, description } = await inDoubt(() => Promise.reject(failure()));

    form.requestSubmit();
    expect(message(form)).toBeNull();
    description.focus();
    await settled();

    expect(message(form).textContent).toContain(DOUBT.title);
    expect(message(form).textContent).not.toContain('O novo pedido');
    expect(document.activeElement).toBe(description);
  });

  it('leaves the screen when the next one succeeds', async () => {
    const onSuccess = vi.fn();
    const { form } = await inDoubt(() => Promise.resolve('saved'), { onSuccess });

    form.requestSubmit();
    await settled();

    expect(message(form)).toBeNull();
    expect(onSuccess).toHaveBeenCalledExactlyOnceWith('saved');
  });
});

describe('checks made before sending', () => {
  it('show their messages and send nothing', async () => {
    const { form, name, submitButton } = projectForm();
    const submit = vi.fn();
    bindForm(form, {
      submit,
      validate: (values) => (values.get('name') ? {} : { name: 'Informe o nome do projeto.' }),
    });

    form.requestSubmit();
    await settled();

    expect(submit).not.toHaveBeenCalled();
    expect(name.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(name);
    expect(submitButton.disabled).toBe(false);
  });

  it('announce the message of the field the person is in, which gets no focus to read it', async () => {
    // Enter pressionado no campo: o foco já está lá, então nada seria lido.
    const { form, name } = projectForm();
    bindForm(form, {
      submit: vi.fn(),
      validate: () => ({ name: 'Informe o nome do projeto.' }),
    });
    name.focus();

    form.requestSubmit();
    await settled();

    const feedback = form.querySelector('.invalid-feedback');
    expect(feedback.getAttribute('role')).toBe('alert');
    expect(feedback.textContent).toBe('Informe o nome do projeto.');
  });

  it('leave the reading to the move of focus when the person is elsewhere', async () => {
    const { form, name, submitButton } = projectForm();
    bindForm(form, {
      submit: vi.fn(),
      validate: () => ({ name: 'Informe o nome do projeto.' }),
    });
    submitButton.focus();

    form.requestSubmit();
    await settled();

    expect(form.querySelector('.invalid-feedback').hasAttribute('role')).toBe(false);
    expect(document.activeElement).toBe(name);
  });

  it('show above the fields the message of a name that is not a field of the form', async () => {
    const { form, name } = projectForm();
    const submit = vi.fn();
    bindForm(form, {
      submit,
      validate: () => ({
        name: 'Informe o nome do projeto.',
        period: 'O prazo termina antes de começar.',
      }),
    });

    form.requestSubmit();
    await settled();

    expect(submit).not.toHaveBeenCalled();
    expect(name.getAttribute('aria-invalid')).toBe('true');
    const alert = form.querySelector('.alert[role="alert"]');
    expect(alert.textContent).toContain('Revise os dados informados');
    expect(alert.textContent).toContain('O prazo termina antes de começar.');
    expect(alert.textContent).not.toContain('Informe o nome do projeto.');
  });

  it('let the submission through once the fields are right', async () => {
    const { form, name } = projectForm();
    const submit = vi.fn().mockResolvedValue(null);
    bindForm(form, {
      submit,
      validate: (values) => (values.get('name') ? {} : { name: 'Informe o nome do projeto.' }),
    });
    form.requestSubmit();
    name.value = 'Atlas';

    form.requestSubmit();
    await settled();

    expect(submit).toHaveBeenCalledTimes(1);
    expect(name.hasAttribute('aria-invalid')).toBe(false);
  });
});

describe('clearErrors', () => {
  it('removes every message, for a form that is shown again', async () => {
    const { form, name } = projectForm();
    const submit = vi
      .fn()
      .mockRejectedValueOnce(validationError([{ field: 'name', code: 'NotNull', message: 'x' }]))
      .mockRejectedValueOnce(new ApiError({ status: 409, code: 'project.archived' }));
    const bound = bindForm(form, { submit });
    form.requestSubmit();
    await settled();
    bound.clearErrors();
    expect(name.hasAttribute('aria-invalid')).toBe(false);

    form.requestSubmit();
    await settled();
    bound.clearErrors();

    expect(form.querySelector('[role="alert"]')).toBeNull();
    expect(form.querySelector('.invalid-feedback')).toBeNull();
  });
});
