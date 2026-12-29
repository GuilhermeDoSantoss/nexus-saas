/**
 * What a failed request means for the person, in their language.
 *
 * The API describes every failure for integrators: a status, a stable `code` and an English
 * `detail` (docs/api/ERROR_CATALOG.md). None of that is shown. This module chooses the wording
 * from `code` and `status` only, so the texts are the interface's own, written once, and a
 * message of the server can never bring internal information to the screen.
 *
 * The messages here are the ones every screen shares: transport, session, permission, rate limit
 * and unavailability. A screen that knows more adds its own texts per code (`messages`): "this
 * project is archived" says more than "the action could not be completed".
 *
 * Order of the decision, first match wins:
 *
 *   1. a change that ended without a verdict: the person must check before repeating, unless the
 *      screen sent it with an idempotency key, in which case repeating is the way to find out;
 *   2. the screen's own text for the code;
 *   3. the shared text for the code;
 *   4. the shared text for the status;
 *   5. the text for anything unexpected.
 */
import {
  ApiError,
  NETWORK_ERROR_CODE,
  TIMEOUT_ERROR_CODE,
  UNEXPECTED_RESPONSE_CODE,
} from './problem.js';

/**
 * @typedef {object} ErrorDescription
 * @property {string} title what happened, in a few words
 * @property {string} message what it means and what the person can do
 * @property {string | null} supportCode correlation id to give to support, when the failure is
 *   one that support would investigate
 * @property {boolean} retryable whether offering to try the same thing again makes sense
 */

/** @typedef {{ title: string, message: string }} ErrorText */

/** A state-changing request that ended without a verdict (see `ApiError.outcomeUnknown`). */
const OUTCOME_UNKNOWN = {
  title: 'Não foi possível confirmar a ação',
  message:
    'Não recebemos a confirmação do servidor, então não sabemos se a alteração foi salva. Atualize a página e confira antes de tentar de novo.',
};

/** What nobody expected. */
const UNEXPECTED = {
  title: 'Algo deu errado do nosso lado',
  message:
    'Tente novamente em instantes. Se o problema continuar, avise quem administra o serviço.',
};

/**
 * The same, when the failure has a support code. Apart because the two are not the same request:
 * asking for a code that is not on the screen would leave the person looking for it.
 */
const UNEXPECTED_WITH_SUPPORT_CODE =
  'Tente novamente em instantes. Se o problema continuar, informe o código de suporte a quem administra o serviço.';

/**
 * The same situation for a creation sent with an idempotency key (idempotency.js). The API carries
 * such a request out once however many times it arrives, so repeating it is safe and is also how
 * the person learns the outcome: the answer of the second attempt is the answer of the first. The
 * condition is in the text because it is what keeps the key the same: edited content is another
 * request.
 */
const OUTCOME_UNKNOWN_SAFE_TO_REPEAT = {
  title: 'Não recebemos a confirmação',
  message:
    'Envie de novo, sem alterar os dados e sem sair desta página. O pedido leva uma chave que impede a duplicidade: se ele já foi atendido, nada é criado outra vez.',
};

/** @type {Record<string, ErrorText>} */
const BY_CODE = {
  [NETWORK_ERROR_CODE]: {
    title: 'Sem conexão com o servidor',
    message: 'Verifique sua conexão com a internet e tente novamente.',
  },
  [TIMEOUT_ERROR_CODE]: {
    title: 'O servidor demorou para responder',
    message: 'Tente novamente em instantes.',
  },
  [UNEXPECTED_RESPONSE_CODE]: UNEXPECTED,
  'request.validation_failed': {
    title: 'Revise os dados informados',
    message: 'Alguns campos precisam de correção antes de continuar.',
  },
  'auth.csrf_rejected': {
    title: 'Não foi possível validar o pedido',
    message: 'Atualize a página e tente novamente.',
  },
  // The role of whoever acts changed while the request ran: nothing was applied. Any change to an
  // organization, to its members or to its invitations may be answered this.
  'organization.membership_changed_concurrently': {
    title: 'Seu papel mudou durante a ação',
    message:
      'Nada foi alterado. Atualize a página para ver o que o seu papel permite agora e tente de novo.',
  },
  'tenant.suspended': {
    title: 'Organização suspensa',
    message:
      'Esta organização está suspensa e não aceita operações no momento. Quem a administra pode pedir a reativação à equipe que opera o Nexus.',
  },
};

/** @type {Record<number, ErrorText>} */
const BY_STATUS = {
  400: {
    title: 'Não foi possível processar o pedido',
    message: 'Confira os dados informados e tente novamente.',
  },
  401: {
    title: 'Sua sessão terminou',
    message: 'Entre novamente para continuar.',
  },
  403: {
    title: 'Você não tem permissão para isso',
    message:
      'Seu papel na organização não permite esta ação. Se precisar dela, fale com quem administra a organização.',
  },
  404: {
    title: 'Não encontramos este item',
    message: 'Ele pode ter sido removido, ou você não tem acesso a ele.',
  },
  // A conflict has many causes (a duplicate, a limit reached, a state that no longer allows the
  // action). The shared text claims none of them; the screen names the cause by code.
  409: {
    title: 'A ação não pôde ser concluída',
    message:
      'A situação atual deste item não permite a ação. Atualize a página para ver o estado mais recente.',
  },
  412: {
    title: 'Alguém alterou este item antes de você',
    message: 'Suas alterações não foram salvas. Veja a versão atual e aplique as mudanças de novo.',
  },
  413: {
    title: 'Conteúdo grande demais',
    message: 'O texto enviado passa do tamanho permitido. Reduza o conteúdo e tente novamente.',
  },
  422: {
    title: 'A ação não é permitida neste momento',
    message: 'Uma regra do produto impede esta alteração. Revise os dados e tente novamente.',
  },
  428: {
    title: 'Atualize a página',
    message:
      'Para salvar, precisamos da versão mais recente deste item. Atualize a página e tente novamente.',
  },
  429: {
    title: 'Muitas tentativas em pouco tempo',
    message: 'Aguarde alguns instantes e tente novamente.',
  },
  503: {
    title: 'Serviço temporariamente indisponível',
    message: 'Estamos com uma instabilidade. Tente novamente em instantes.',
  },
};

/**
 * Failures after which trying the same thing again can work without leaving the page: the ones
 * that end by themselves (no connection, a busy server, a rate limit), and the session that
 * ended, which the person restores by signing in again in another tab.
 */
const RETRYABLE_STATUS = new Set([0, 401, 429, 500, 502, 503, 504]);

/**
 * Reads an entry of a lookup table by a key that came from a response.
 *
 * Only the table's own entries count. A plain property read would also answer for the names every
 * object inherits (`constructor`, `toString`), and a code or a field with such a name would put a
 * function where a text is expected.
 *
 * @template T
 * @param {Record<string | number, T>} table the lookup table
 * @param {unknown} key the key, as received
 * @returns {T | undefined} the entry, or undefined when the table has none of its own
 */
function entry(table, key) {
  return (typeof key === 'string' || typeof key === 'number') && Object.hasOwn(table, key)
    ? table[key]
    : undefined;
}

/**
 * Describes a failure for the person.
 *
 * @param {unknown} error what a call of the API threw
 * @param {object} [options]
 * @param {Record<string, ErrorText>} [options.messages] the screen's own texts, by `code`
 * @param {boolean} [options.safeToRepeat] true only when the failed request carried an
 *   idempotency key that the screen sends again with the same content; a change that ended
 *   without a verdict is then described as safe to repeat
 * @returns {ErrorDescription}
 */
export function describeError(error, { messages = {}, safeToRepeat = false } = {}) {
  if (!(error instanceof ApiError)) {
    // Not an answer of the API: a defect of the interface itself. Nothing of it is shown.
    return { ...UNEXPECTED, supportCode: null, retryable: true };
  }
  if (error.outcomeUnknown) {
    return safeToRepeat
      ? { ...OUTCOME_UNKNOWN_SAFE_TO_REPEAT, supportCode: error.correlationId, retryable: true }
      : { ...OUTCOME_UNKNOWN, supportCode: error.correlationId, retryable: false };
  }
  const own = entry(messages, error.code);
  const text = own ?? entry(BY_CODE, error.code) ?? entry(BY_STATUS, error.status) ?? UNEXPECTED;
  // Only for what support would look up: a failure of the service, or an answer nobody expected.
  // A refusal the person can understand and act on needs no code.
  const supportCode = error.status >= 500 || text === UNEXPECTED ? error.correlationId : null;

  let { message } = text;
  if (error.status === 429 && !own) {
    // The wait is announced with the server's number unless the screen wrote its own text.
    message = rateLimitMessage(error);
  } else if (text === UNEXPECTED && supportCode) {
    message = UNEXPECTED_WITH_SUPPORT_CODE;
  }
  return {
    title: text.title,
    message,
    supportCode,
    retryable: RETRYABLE_STATUS.has(error.status) || text === UNEXPECTED,
  };
}

/**
 * The wait to announce after a rate limit, with the number the server gave when it gave one.
 *
 * @param {ApiError} error a `429`
 * @returns {string}
 */
function rateLimitMessage(error) {
  const seconds = error.retryAfterSeconds;
  if (seconds === null) {
    return BY_STATUS[429].message;
  }
  if (seconds < 60) {
    return `Aguarde ${seconds} ${seconds === 1 ? 'segundo' : 'segundos'} e tente novamente.`;
  }
  const minutes = Math.ceil(seconds / 60);
  return `Aguarde ${minutes} ${minutes === 1 ? 'minuto' : 'minutos'} e tente novamente.`;
}

/**
 * Rules of field validation the API reports in `details[].code` (docs/api/ERROR_CATALOG.md,
 * section 5), in the person's language. `details[].message` is written for integrators and is
 * not shown.
 *
 * @type {Record<string, string>}
 */
const FIELD_RULES = {
  NotNull: 'Preencha este campo.',
  Size: 'O tamanho do texto está fora do permitido.',
  typeMismatch: 'O formato informado não é válido.',
};

const INVALID_FIELD = 'O valor informado não é válido.';

/**
 * The field errors of a refused request, by field name.
 *
 * Two shapes of the API become the same answer here. A body that fails validation is a `400`
 * with `details`, one entry per rejected field. A value the domain refuses is a `400` with a code
 * of its own and no field (`project.invalid_name`); the screen says which field that code is about.
 *
 * @param {unknown} error what a call of the API threw
 * @param {object} [options]
 * @param {Record<string, { field: string, message: string }>} [options.fieldsByCode] for the
 *   codes that are about one field of the form: which field, and what to tell the person
 * @param {Record<string, string>} [options.fieldMessages] the screen's own text for a field,
 *   replacing the generic text of the rule
 * @returns {Map<string, string>} field name to message; empty when the error names no field
 */
export function describeFieldErrors(error, { fieldsByCode = {}, fieldMessages = {} } = {}) {
  const fields = new Map();
  if (!(error instanceof ApiError)) {
    return fields;
  }
  const single = entry(fieldsByCode, error.code);
  if (single) {
    fields.set(single.field, single.message);
  }
  for (const detail of error.details) {
    const { field, code: rule } = /** @type {{ field?: unknown, code?: unknown }} */ (detail ?? {});
    if (typeof field !== 'string' || fields.has(field)) {
      continue;
    }
    fields.set(field, entry(fieldMessages, field) ?? entry(FIELD_RULES, rule) ?? INVALID_FIELD);
  }
  return fields;
}
