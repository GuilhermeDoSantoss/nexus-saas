/**
 * What a failure means for the person: chosen from `status` and `code` only, in Portuguese, and
 * never from the text the API wrote for integrators.
 */
import { describe, expect, it } from 'vitest';
import { describeError, describeFieldErrors } from '../../src/shared/api/error-messages.js';
import {
  ApiError,
  BODILESS_REFUSAL_CODE,
  networkError,
  timeoutError,
  UNEXPECTED_RESPONSE_CODE,
} from '../../src/shared/api/problem.js';

/** Text only the API could have written; no description may ever contain it. */
const INTERNAL =
  'org.postgresql.util.PSQLException: ERROR: relation "projects" at JdbcProjectRepository.java:88';

const refusal = (status, code, extra = {}) =>
  new ApiError({ status, code, detail: INTERNAL, correlationId: 'c-123', ...extra });

describe('describeError', () => {
  it.each([
    [400, 'request.malformed_body', 'Não foi possível processar o pedido'],
    [400, 'request.validation_failed', 'Revise os dados informados'],
    [401, 'auth.session_expired', 'Sua sessão terminou'],
    [403, 'authorization.permission_denied', 'Você não tem permissão para isso'],
    [403, 'tenant.suspended', 'Organização suspensa'],
    [403, 'auth.csrf_rejected', 'Não foi possível validar o pedido'],
    [404, 'project.not_found', 'Não encontramos este item'],
    [409, 'project.archived', 'A ação não pôde ser concluída'],
    [412, 'task.version_mismatch', 'Alguém alterou este item antes de você'],
    [413, 'request.body_too_large', 'Conteúdo grande demais'],
    [422, 'task.assignee_not_eligible', 'A ação não é permitida neste momento'],
    [428, 'request.precondition_required', 'Atualize a página'],
    [429, 'request.rate_limited', 'Muitas tentativas em pouco tempo'],
    [503, 'platform.dependency_unavailable', 'Serviço temporariamente indisponível'],
  ])('has a text of its own for %i %s', (status, code, title) => {
    const description = describeError(refusal(status, code));

    expect(description.title).toBe(title);
    expect(description.message).not.toBe('');
  });

  it.each([
    [400, 'request.malformed_body'],
    [403, 'authorization.permission_denied'],
    [409, 'project.archived'],
    [500, 'platform.internal_error'],
    [502, UNEXPECTED_RESPONSE_CODE],
  ])('never shows what the API wrote for integrators (%i %s)', (status, code) => {
    const description = describeError(refusal(status, code));

    expect(JSON.stringify(description)).not.toContain('PSQLException');
    expect(JSON.stringify(description)).not.toContain('JdbcProjectRepository');
  });

  it('describes a failure of the server as unexpected, with the code for support', () => {
    expect(describeError(refusal(500, 'platform.internal_error'))).toEqual({
      title: 'Algo deu errado do nosso lado',
      message: expect.stringContaining('código de suporte'),
      supportCode: 'c-123',
      retryable: true,
    });
  });

  it.each([
    [405, 'request.method_not_allowed'],
    [406, 'request.not_acceptable'],
    [415, 'request.unsupported_media_type'],
    [418, 'something.new'],
    [200, UNEXPECTED_RESPONSE_CODE],
  ])('treats %i %s as unexpected: the person did nothing wrong', (status, code) => {
    const description = describeError(refusal(status, code));

    expect(description.title).toBe('Algo deu errado do nosso lado');
    expect(description.supportCode).toBe('c-123');
  });

  it.each([
    [403, 'authorization.permission_denied'],
    [404, 'project.not_found'],
    [409, 'project.archived'],
    [412, 'task.version_mismatch'],
    [429, 'request.rate_limited'],
  ])('shows no support code for a refusal the person can understand (%i)', (status, code) => {
    expect(describeError(refusal(status, code)).supportCode).toBeNull();
  });

  it.each([
    [500, 'platform.internal_error'],
    [503, 'platform.dependency_unavailable'],
    [504, UNEXPECTED_RESPONSE_CODE],
  ])('shows the support code for a failure of the service (%i)', (status, code) => {
    expect(describeError(refusal(status, code)).supportCode).toBe('c-123');
  });

  it('tells a lost connection from a slow server', () => {
    expect(describeError(networkError())).toMatchObject({
      title: 'Sem conexão com o servidor',
      retryable: true,
      supportCode: null,
    });
    expect(describeError(timeoutError())).toMatchObject({
      title: 'O servidor demorou para responder',
      retryable: true,
    });
  });

  it.each([
    [0, true],
    // The session comes back when the person signs in again in another tab.
    [401, true],
    [429, true],
    [500, true],
    [502, true],
    [503, true],
    [504, true],
    [400, false],
    [403, false],
    [404, false],
    [409, false],
    [412, false],
    [422, false],
  ])('says whether trying again can work (status %i: %s)', (status, retryable) => {
    const error = status === 0 ? networkError() : refusal(status, 'some.code');

    expect(describeError(error).retryable).toBe(retryable);
  });

  it.each([
    [403, 'Você não tem permissão para isso', false],
    [404, 'Não encontramos este item', false],
    [429, 'Muitas tentativas em pouco tempo', true],
  ])(
    'describes a refusal that came without a body by its status (%i)',
    (status, title, retryable) => {
      // A refused `HEAD`: the application answered, and only the code could not be sent.
      const description = describeError(refusal(status, BODILESS_REFUSAL_CODE));

      expect(description.title).toBe(title);
      expect(description.retryable).toBe(retryable);
      expect(description.supportCode).toBeNull();
    },
  );

  it.each(['constructor', 'toString', '__proto__', 'hasOwnProperty'])(
    'takes the code %s for what it is, an unknown code',
    (code) => {
      const description = describeError(refusal(418, code), { messages: {} });

      expect(description.title).toBe('Algo deu errado do nosso lado');
      expect(typeof description.message).toBe('string');
    },
  );

  it('claims no cause for a conflict it knows nothing about', () => {
    const description = describeError(refusal(409, 'entitlements.quota_exceeded'));

    expect(description.message).toBe(
      'A situação atual deste item não permite a ação. Atualize a página para ver o estado mais recente.',
    );
  });

  it('describes what is not an answer of the API as unexpected, showing nothing of it', () => {
    const description = describeError(new TypeError(INTERNAL));

    expect(description).toEqual({
      title: 'Algo deu errado do nosso lado',
      // There is no code on the screen, so the person is not told to pass one on.
      message:
        'Tente novamente em instantes. Se o problema continuar, avise quem administra o serviço.',
      supportCode: null,
      retryable: true,
    });
  });

  it('does not ask for a support code that a failure of the service came without', () => {
    const description = describeError(
      new ApiError({ status: 500, code: 'platform.internal_error' }),
    );

    expect(description.supportCode).toBeNull();
    expect(description.message).not.toContain('código de suporte');
  });
});

describe('a change that ended without a verdict', () => {
  it.each([
    ['got no answer', networkError({ write: true })],
    ['timed out', timeoutError({ write: true })],
    ['failed on the server', refusal(500, 'platform.internal_error', { write: true })],
    [
      'was answered by something in front of the application',
      refusal(503, 'client.unexpected_response', { write: true }),
    ],
  ])('tells the person to check before repeating when it %s', (_case, error) => {
    const description = describeError(error);

    expect(description.title).toBe('Não foi possível confirmar a ação');
    expect(description.message).toContain('confira antes de tentar de novo');
    expect(description.retryable).toBe(false);
  });

  it('wins over the text of the screen: nothing the screen knows makes the outcome known', () => {
    const description = describeError(refusal(500, 'platform.internal_error', { write: true }), {
      messages: {
        'platform.internal_error': { title: 'Tente de novo', message: 'Repita o envio.' },
      },
    });

    expect(description.title).toBe('Não foi possível confirmar a ação');
  });

  it('does not apply to the unavailability the application reports: it can be repeated', () => {
    // The contract of every operation: "nada foi alterado e o pedido pode ser repetido".
    const description = describeError(
      refusal(503, 'platform.dependency_unavailable', { write: true }),
    );

    expect(description.title).toBe('Serviço temporariamente indisponível');
    expect(description.message).toContain('Tente novamente');
    expect(description.retryable).toBe(true);
  });

  it('does not apply to a refusal, which did nothing', () => {
    const description = describeError(refusal(409, 'project.archived', { write: true }));

    expect(description.title).toBe('A ação não pôde ser concluída');
  });
});

describe('a change without a verdict that carries an idempotency key', () => {
  it.each([
    ['got no answer', networkError({ write: true })],
    ['timed out', timeoutError({ write: true })],
    ['failed on the server', refusal(500, 'platform.internal_error', { write: true })],
  ])('may be sent again when it %s, and the person is told why that is safe', (_case, error) => {
    const description = describeError(error, { safeToRepeat: true });

    expect(description.title).toBe('Não recebemos a confirmação');
    expect(description.message).toContain('Envie de novo, sem alterar os dados');
    expect(description.message).toContain('nada é criado outra vez');
    expect(description.message).not.toContain(INTERNAL);
    expect(description.retryable).toBe(true);
  });

  it('changes nothing for a failure whose outcome is known', () => {
    const refused = refusal(409, 'organization.slug_unavailable', { write: true });
    const unavailable = refusal(503, 'platform.dependency_unavailable', { write: true });

    expect(describeError(refused, { safeToRepeat: true })).toEqual(describeError(refused));
    expect(describeError(unavailable, { safeToRepeat: true })).toEqual(describeError(unavailable));
  });

  it('changes nothing for a read, which has no outcome to be unsure of', () => {
    expect(describeError(networkError(), { safeToRepeat: true })).toEqual(
      describeError(networkError()),
    );
  });
});

describe('the wait after a rate limit', () => {
  it.each([
    [1, 'Aguarde 1 segundo e tente novamente.'],
    [12, 'Aguarde 12 segundos e tente novamente.'],
    [59, 'Aguarde 59 segundos e tente novamente.'],
    [60, 'Aguarde 1 minuto e tente novamente.'],
    [61, 'Aguarde 2 minutos e tente novamente.'],
    [600, 'Aguarde 10 minutos e tente novamente.'],
  ])('is announced with the number the server gave (%i s)', (retryAfterSeconds, message) => {
    const description = describeError(refusal(429, 'request.rate_limited', { retryAfterSeconds }));

    expect(description.message).toBe(message);
  });

  it('is announced without a number when the server gave none', () => {
    expect(describeError(refusal(429, 'request.rate_limited')).message).toBe(
      'Aguarde alguns instantes e tente novamente.',
    );
  });
});

describe('the texts of a screen', () => {
  const messages = {
    'project.archived': {
      title: 'Projeto arquivado',
      message: 'Projetos arquivados ficam somente para leitura.',
    },
  };

  it('replace the shared text for their code', () => {
    expect(describeError(refusal(409, 'project.archived'), { messages })).toEqual({
      title: 'Projeto arquivado',
      message: 'Projetos arquivados ficam somente para leitura.',
      supportCode: null,
      retryable: false,
    });
  });

  it('leave every other code with the shared text', () => {
    expect(describeError(refusal(409, 'task.invalid_transition'), { messages }).title).toBe(
      'A ação não pôde ser concluída',
    );
  });
});

describe('describeFieldErrors', () => {
  const validation = (details) =>
    new ApiError({ status: 400, code: 'request.validation_failed', details });

  it('translates the rule of each rejected field', () => {
    const fields = describeFieldErrors(
      validation([
        { field: 'name', code: 'NotNull', message: 'must not be null' },
        { field: 'description', code: 'Size', message: 'size must be between 0 and 2000' },
        { field: 'dueDate', code: 'typeMismatch', message: 'has an invalid format' },
      ]),
    );

    expect(Object.fromEntries(fields)).toEqual({
      name: 'Preencha este campo.',
      description: 'O tamanho do texto está fora do permitido.',
      dueDate: 'O formato informado não é válido.',
    });
  });

  it('never shows the message the API wrote, even for a rule it does not know', () => {
    const fields = describeFieldErrors(
      validation([{ field: 'name', code: 'SomethingNew', message: INTERNAL }]),
    );

    expect(fields.get('name')).toBe('O valor informado não é válido.');
  });

  it.each(['constructor', 'toString', '__proto__'])(
    'reads a field or a rule named %s as plain data',
    (name) => {
      const fields = describeFieldErrors(validation([{ field: name, code: name, message: 'x' }]), {
        fieldMessages: {},
      });

      expect([...fields]).toEqual([[name, 'O valor informado não é válido.']]);
    },
  );

  it('prefers the text the screen wrote for a field', () => {
    const fields = describeFieldErrors(
      validation([{ field: 'name', code: 'Size', message: 'x' }]),
      { fieldMessages: { name: 'Use até 150 caracteres.' } },
    );

    expect(fields.get('name')).toBe('Use até 150 caracteres.');
  });

  it('keeps the first error of a field reported twice', () => {
    const fields = describeFieldErrors(
      validation([
        { field: 'name', code: 'NotNull', message: 'x' },
        { field: 'name', code: 'Size', message: 'y' },
      ]),
    );

    expect([...fields]).toEqual([['name', 'Preencha este campo.']]);
  });

  it('ignores entries without a field: they are about the request as a whole', () => {
    const fields = describeFieldErrors(
      validation([{ code: 'ConsistentPeriod', message: 'end must be after start' }, null, 'x']),
    );

    expect(fields.size).toBe(0);
  });

  it('points a refusal of the domain at the field the screen names for its code', () => {
    const error = new ApiError({ status: 400, code: 'project.invalid_name', detail: INTERNAL });

    const fields = describeFieldErrors(error, {
      fieldsByCode: {
        'project.invalid_name': { field: 'name', message: 'Use de 1 a 150 caracteres.' },
      },
    });

    expect([...fields]).toEqual([['name', 'Use de 1 a 150 caracteres.']]);
  });

  it('names no field for an error that is about none, or that is not of the API', () => {
    expect(describeFieldErrors(new ApiError({ status: 409, code: 'project.archived' })).size).toBe(
      0,
    );
    expect(describeFieldErrors(new Error('boom')).size).toBe(0);
  });
});
