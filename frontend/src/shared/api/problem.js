/**
 * Os erros do backend-for-frontend como a interface os vê.
 *
 * A API responde toda falha com um documento Problem Details (RFC 9457, docs/api/ERROR_CATALOG.md):
 * `status`, um `code` estável, um `detail` legível e um `correlationId`. Este módulo transforma
 * esse documento, ou a ausência de qualquer resposta, em um único tipo de erro, para que uma tela
 * decida por `status` e `code`, nunca por texto.
 *
 * Nada daqui é mostrado à pessoa como veio: `detail` é escrito para quem integra, no idioma da API.
 * O texto para pessoas vem de error-messages.js. Dois valores de uma resposta chegam à tela, cada
 * um em uma forma conferida aqui antes: `correlationId`, que a pessoa informa ao suporte, só no
 * formato que o backend emite; e a espera do `Retry-After`, só como número de segundos.
 */

/** Código usado quando a requisição não teve resposta (sem rede, DNS, conexão derrubada). */
export const NETWORK_ERROR_CODE = 'client.network_unreachable';

/** Código usado quando nenhuma resposta chegou no tempo que o cliente aceita esperar. */
export const TIMEOUT_ERROR_CODE = 'client.request_timeout';

/**
 * Código usado quando a resposta não é o que o contrato promete: um erro que não é um documento
 * Problem Details, ou um sucesso cujo corpo não é JSON legível.
 */
export const UNEXPECTED_RESPONSE_CODE = 'client.unexpected_response';

/**
 * Código usado quando a aplicação recusou uma requisição cuja resposta não tem corpo por definição
 * (um `HEAD`): o status é o da aplicação, e o código que diria mais não foi enviado. O texto então
 * é escolhido só pelo status.
 */
export const BODILESS_REFUSAL_CODE = 'client.refusal_without_body';

/**
 * Código do "indisponível, tente de novo" da própria aplicação (`503`). O contrato afirma, para
 * toda operação, que nada foi alterado quando ela responde isto (openapi/nexus-api.yaml,
 * docs/api/ERROR_CATALOG.md): a transação não pôde ser aberta ou foi desfeita antes do pedido de
 * gravação. Uma conexão perdida durante a gravação não chega com este código: ela responde `500
 * platform.outcome_unknown`.
 */
export const DEPENDENCY_UNAVAILABLE_CODE = 'platform.dependency_unavailable';

/**
 * Os códigos com que a aplicação responde `503` e afirma que nada foi alterado. O das compras é
 * respondido antes de gravar e antes de chamar o provedor (docs/api/ERROR_CATALOG.md): tratá-lo
 * como dúvida mandaria a pessoa procurar uma cobrança que não pode existir.
 */
const NOTHING_CHANGED_CODES = new Set([
  DEPENDENCY_UNAVAILABLE_CODE,
  'payment.purchases_unavailable',
]);

/**
 * Um identificador de correlação como o backend o emite e aceita (docs/api/ERROR_CATALOG.md, seção
 * 6). O valor é mostrado à pessoa como código de suporte, então qualquer outra coisa que um
 * intermediário tenha posto no lugar não é repassada.
 */
const CORRELATION_ID = /^[A-Za-z0-9][A-Za-z0-9._-]{7,63}$/;

/**
 * O identificador de correlação de uma resposta, quando é um.
 *
 * @param {unknown} value o que o cabeçalho ou o documento de problema trouxe
 * @returns {string | null} o identificador, ou null quando ausente ou fora do formato do backend
 */
function correlationIdOf(value) {
  return typeof value === 'string' && CORRELATION_ID.test(value) ? value : null;
}

/** Uma chamada ao backend que falhou. */
export class ApiError extends Error {
  /**
   * @param {object} problem
   * @param {number} problem.status status HTTP, ou 0 quando não houve resposta
   * @param {string} problem.code código estável do catálogo, ou um dos códigos `client.*` acima
   * @param {string} [problem.detail] descrição para quem integra; não é mensagem para a tela
   * @param {string | null} [problem.correlationId] identificador da requisição nos logs do servidor
   * @param {Array<object>} [problem.details] erros de validação por campo, quando a API os envia
   * @param {number | null} [problem.retryAfterSeconds] espera pedida pelo servidor (`Retry-After`)
   * @param {boolean} [problem.write] se a requisição que falhou pretendia alterar algo
   */
  constructor({
    status,
    code,
    detail = '',
    correlationId = null,
    details = [],
    retryAfterSeconds = null,
    write = false,
  }) {
    super(`${status} ${code}`);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.correlationId = correlationId;
    this.details = details;
    this.retryAfterSeconds = retryAfterSeconds;
    /**
     * Verdadeiro quando uma requisição que altera algo terminou sem veredito: ela pode ter sido
     * cumprida ou não. Uma recusa (4xx) é um veredito, a requisição não fez nada, e também o é o
     * `503` da própria aplicação que o contrato define como "nada foi alterado". Não são: resposta
     * nenhuma, qualquer outra falha do servidor (um `500`, inclusive o `platform.outcome_unknown`,
     * com que a aplicação diz que ela mesma não sabe, ou um `503` escrito por algo na frente da
     * aplicação) e um sucesso que não pôde ser lido. A alteração pode estar salva. As telas então
     * consultam o estado real ou pedem à pessoa que o confira antes de repetir, e nunca repetem por
     * conta própria.
     */
    this.outcomeUnknown =
      write &&
      (status === 0 ||
        (status >= 500 && !(status === 503 && NOTHING_CHANGED_CODES.has(code))) ||
        (status >= 200 && status < 300));
    /**
     * Verdadeiro quando este `401` foi entregue a um ouvinte da página (`onSessionLost` em
     * http-client.js): a página como um todo está avisando a pessoa de que a sessão terminou, e um
     * componente não pode dizer o mesmo outra vez. Falso significa que ninguém mais dirá.
     */
    this.sessionLossAnnounced = false;
  }
}

/**
 * A espera que o servidor pediu, do cabeçalho `Retry-After`.
 *
 * A API envia segundos inteiros, nunca menos de um (docs/security/RATE_LIMITING.md). A outra forma
 * que o HTTP permite, uma data, não é usada por esta API; ela e qualquer coisa ilegível contam como
 * ausência de indicação, e a tela então pede "um momento" em vez de citar um número em que não pode
 * confiar.
 *
 * @param {Response} response a resposta recusada
 * @returns {number | null} segundos de espera, ou null quando o cabeçalho falta ou é ilegível
 */
function retryAfterSeconds(response) {
  const value = response.headers.get('Retry-After');
  if (value === null || !/^\d{1,5}$/.test(value.trim())) {
    return null;
  }
  const seconds = Number(value.trim());
  return seconds > 0 ? seconds : null;
}

/**
 * Se um erro é uma sessão que terminou e que a página já está anunciando.
 *
 * Um componente pergunta isto antes de dizer qualquer coisa sobre uma falha: a pessoa precisa ouvir
 * uma vez que a sessão terminou, da página quando ela acompanha a sessão (session-recovery.js), do
 * componente quando ninguém mais dirá.
 *
 * @param {unknown} error o que uma chamada da API lançou
 * @returns {boolean}
 */
export function isAnnouncedSessionLoss(error) {
  return error instanceof ApiError && error.sessionLossAnnounced;
}

/**
 * Constrói o erro de uma resposta cujo status não é de sucesso.
 *
 * O corpo só é lido como JSON quando o servidor diz que é um documento Problem Details; qualquer
 * outra coisa (uma página HTML de um proxy, um corpo vazio) vira `client.unexpected_response` com o
 * status real, e o identificador de correlação ainda é lido do cabeçalho quando presente.
 *
 * Um `HEAD` recusado é a exceção: ele traz os cabeçalhos da recusa e, por definição, nenhum corpo.
 * Quando esses cabeçalhos dizem que foi a aplicação que respondeu, o status é confiável e o erro
 * recebe `client.refusal_without_body`; lê-lo como resposta inesperada descreveria um simples "não
 * encontrado" como falha do serviço.
 *
 * @param {Response} response uma resposta com `ok === false`
 * @param {object} [request]
 * @param {boolean} [request.write] se a requisição pretendia alterar algo
 * @param {boolean} [request.bodiless] se a resposta não tem corpo por definição (`HEAD`)
 * @returns {Promise<ApiError>} nunca rejeita: um corpo ilegível ainda produz um objeto de erro
 */
export async function toApiError(response, { write = false, bodiless = false } = {}) {
  const correlationId = correlationIdOf(response.headers.get('X-Correlation-Id'));
  const contentType = response.headers.get('Content-Type') ?? '';
  const common = { status: response.status, retryAfterSeconds: retryAfterSeconds(response), write };
  if (contentType.includes('application/problem+json')) {
    if (bodiless) {
      return new ApiError({ ...common, code: BODILESS_REFUSAL_CODE, correlationId });
    }
    try {
      const problem = await response.json();
      return new ApiError({
        ...common,
        code: typeof problem.code === 'string' ? problem.code : UNEXPECTED_RESPONSE_CODE,
        detail: typeof problem.detail === 'string' ? problem.detail : '',
        correlationId: correlationIdOf(problem.correlationId) ?? correlationId,
        details: Array.isArray(problem.details) ? problem.details : [],
      });
    } catch {
      // Segue adiante: um corpo que se diz documento de problema e não é JSON válido.
    }
  }
  return new ApiError({ ...common, code: UNEXPECTED_RESPONSE_CODE, correlationId });
}

/**
 * O erro de um sucesso cujo corpo não pode ser lido como JSON: a página de um proxy que respondeu
 * no lugar da aplicação, um corpo cortado no caminho ou um documento sem o que o contrato promete.
 * Quem chamou pediu dados e não recebeu nenhum, então isto é uma falha como qualquer outra, com o
 * status que o servidor de fato enviou.
 *
 * @param {Response} response uma resposta com `ok === true` cujo corpo não era o prometido
 * @param {object} [request]
 * @param {boolean} [request.write] se a requisição pretendia alterar algo
 * @returns {ApiError} o status real e o código `client.unexpected_response`
 */
export function unreadableBodyError(response, { write = false } = {}) {
  return new ApiError({
    status: response.status,
    code: UNEXPECTED_RESPONSE_CODE,
    correlationId: correlationIdOf(response.headers.get('X-Correlation-Id')),
    write,
  });
}

/**
 * O erro de uma requisição que não teve resposta nenhuma.
 *
 * @param {object} [request]
 * @param {boolean} [request.write] se a requisição pretendia alterar algo
 * @returns {ApiError} status 0 e o código `client.network_unreachable`
 */
export function networkError({ write = false } = {}) {
  return new ApiError({ status: 0, code: NETWORK_ERROR_CODE, write });
}

/**
 * O erro de uma requisição que o cliente deixou de esperar.
 *
 * @param {object} [request]
 * @param {boolean} [request.write] se a requisição pretendia alterar algo
 * @returns {ApiError} status 0 e o código `client.request_timeout`
 */
export function timeoutError({ write = false } = {}) {
  return new ApiError({ status: 0, code: TIMEOUT_ERROR_CODE, write });
}
