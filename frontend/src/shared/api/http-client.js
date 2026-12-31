/**
 * O único cliente HTTP da interface: toda chamada ao backend passa por este módulo, para que as
 * regras abaixo valham em todas as telas e não possam ser esquecidas em uma delas.
 *
 * - Só a mesma origem. O destino é sempre um caminho desta aplicação; o navegador anexa o cookie de
 *   sessão porque a requisição é da mesma origem (`credentials: 'same-origin'`), e nenhuma chamada
 *   vai ao provedor de identidade nem a outro servidor.
 * - Nenhum token é lido, guardado ou enviado por este código. A sessão vive em um cookie
 *   `HttpOnly`, que o script não enxerga, e nada é escrito em `localStorage` ou `sessionStorage`.
 * - Toda requisição que altera algo leva o token CSRF (csrf.js). `GET` e `HEAD` não levam: não
 *   alteram nada, e enviar o token neles só o espalharia.
 * - Uma falha é sempre um `ApiError` (problem.js), tenha o servidor respondido com um documento
 *   Problem Details, com outra coisa, com um sucesso que não pode ser lido, tarde demais ou de
 *   jeito nenhum. A única exceção é a requisição que quem chamou cancelou, que termina com o
 *   próprio cancelamento.
 * - Um sucesso só conta quando a resposta é a que o contrato promete. Um `200` ou um `201` sem
 *   corpo não é: algo no caminho cortou a resposta, e a alteração fica sem veredito. Resposta sem
 *   corpo por contrato é o `204`.
 * - Nada é repetido sem que quem chamou saiba, com uma única exceção, que não pode aplicar uma
 *   alteração duas vezes ({@link CSRF_REJECTED_CODE}). Uma alteração que terminou sem veredito é
 *   informada como tal (`ApiError.outcomeUnknown`), e repeti-la é decisão da pessoa.
 * - Uma requisição espera um tempo limitado ({@link DEFAULT_TIMEOUT_MS}), para nenhuma tela ficar
 *   carregando para sempre atrás de uma conexão que parou de responder.
 * - Uma sessão perdida (`401`) é anunciada a quem se registrou com {@link onSessionLost}, uma vez
 *   por requisição que falhou, além de ser lançada para quem chamou.
 */
import { CSRF_HEADER, readCsrfToken } from './csrf.js';
import {
  ApiError,
  networkError,
  timeoutError,
  toApiError,
  unreadableBodyError,
} from './problem.js';
import { anySignal } from '../utils/cancellation.js';

/** Caminho base da API do navegador, do backend-for-frontend. */
export const API_BASE_PATH = '/app/api/v1';

/**
 * Quanto uma requisição espera pela resposta. O servidor desiste do próprio trabalho antes disso
 * (um comando no banco tem limite de 8 s, uma conexão é aguardada por 3 s, e a resposta do banco,
 * por 15 s), então uma resposta que demora mais do que isto não vem: a espera só existe para a
 * conexão que trava em silêncio.
 */
export const DEFAULT_TIMEOUT_MS = 30_000;

const SAFE_METHODS = new Set(['GET', 'HEAD']);

/**
 * A única recusa depois da qual a mesma requisição é enviada uma segunda vez.
 *
 * O backend confere o token CSRF em um filtro, antes de qualquer controller: uma requisição
 * recusada com este código não foi executada, e enviá-la de novo não pode aplicar uma alteração
 * duas vezes. Acontece quando o cookie do token muda entre ser lido e a requisição chegar (uma
 * entrada ou uma saída em outra aba). A sessão é lida de novo, o que emite o token atual, e a
 * requisição é repetida uma vez (docs/api/ERROR_CATALOG.md, `auth.csrf_rejected`).
 */
const CSRF_REJECTED_CODE = 'auth.csrf_rejected';

/** Formato que a API aceita em `Idempotency-Key` (openapi/nexus-api.yaml). */
const IDEMPOTENCY_KEY = /^[A-Za-z0-9_-]{16,128}$/;

/**
 * Uma etiqueta de entidade forte, como a RFC 9110 a escreve: entre aspas, sem o prefixo `W/`. A API
 * responde `428` a `*` e `412` a uma etiqueta fraca (docs/api/CONDITIONAL_REQUESTS.md); nenhuma das
 * duas é enviada.
 */
const STRONG_ENTITY_TAG = /^"[\x21\x23-\x7e\x80-\xff]*"$/;

/**
 * @typedef {object} RequestOptions
 * @property {string} [method] método HTTP; GET por padrão
 * @property {unknown} [body] valor enviado como JSON; omitido quando undefined
 * @property {Record<string, string>} [headers] cabeçalhos a mais
 * @property {AbortSignal} [signal] cancela a requisição quando abortado
 * @property {string} [ifMatch] o `ETag` da versão que está sendo alterada, exatamente como foi
 *   recebido; exigido por toda alteração de um recurso com versão, que sem ele a API recusa com
 *   `428`
 * @property {string} [idempotencyKey] chave da intenção da pessoa (idempotency.js); com ela, a API
 *   executa uma só vez uma requisição repetida
 * @property {number} [timeoutMs] quanto esperar pela resposta; {@link DEFAULT_TIMEOUT_MS} por
 *   padrão
 * @property {boolean} [announceSessionLoss] false para as chamadas cujo `401` é uma resposta
 *   esperada, e não uma sessão perdida no meio do trabalho; true por padrão
 */

/** @type {Set<(error: ApiError) => void>} */
const sessionLossListeners = new Set();

/**
 * Registra quem é avisado quando uma requisição descobre que não há sessão.
 *
 * Uma sessão termina pelos seus prazos com a página aberta. A requisição que descobre isso falha
 * com `401` como qualquer outro erro, e o ouvinte é o que transforma essa falha em uma única reação
 * da página inteira (session-recovery.js), em vez de uma mensagem diferente em cada tela.
 *
 * @param {(error: ApiError) => void} listener chamado com o erro `401` de cada requisição que
 *   falhou
 * @returns {() => void} remove o ouvinte
 */
export function onSessionLost(listener) {
  sessionLossListeners.add(listener);
  return () => {
    sessionLossListeners.delete(listener);
  };
}

/**
 * Envia uma requisição a um caminho desta aplicação.
 *
 * @param {string} path caminho absoluto nesta origem, por exemplo `/app/logout`
 * @param {RequestOptions} [options]
 * @returns {Promise<unknown>} o corpo JSON lido, ou null quando a resposta não tem conteúdo por
 *   contrato
 * @throws {ApiError} com qualquer status fora de 2xx, com um sucesso cujo corpo não é JSON legível,
 *   quando nenhuma resposta chega e quando ela demora mais do que o limite
 * @throws {unknown} a razão de `signal` (um `AbortError` por padrão) quando quem chamou cancela
 * @throws {TypeError} quando `path` não é um caminho desta origem, ou um cabeçalho opcional está
 *   malformado
 */
export async function send(path, options) {
  return (await exchange(path, options)).data;
}

/**
 * Envia uma requisição à API do navegador.
 *
 * @param {string} resource caminho sob a base da API, começando com `/`, por exemplo `/session`
 * @param {RequestOptions} [options]
 * @returns {Promise<unknown>} o corpo JSON lido, ou null quando a resposta não tem conteúdo por
 *   contrato
 * @throws {ApiError} veja {@link send}
 */
export function request(resource, options) {
  return send(`${API_BASE_PATH}${resource}`, options);
}

/**
 * Envia uma requisição à API do navegador para um recurso que tem versão.
 *
 * Várias pessoas podem alterar a mesma organização, o mesmo projeto ou a mesma tarefa. Uma leitura
 * devolve em `ETag` a versão que viu, e uma alteração precisa nomear essa versão em `ifMatch`:
 * quando outra pessoa alterou o recurso nesse meio tempo, a API recusa com `412` em vez de
 * sobrescrever o trabalho dela. A etiqueta é guardada exatamente como veio, ao lado do valor que
 * descreve, e nunca é montada nem editada aqui.
 *
 * @template T
 * @param {string} resource caminho sob a base da API, começando com `/`
 * @param {RequestOptions} [options]
 * @returns {Promise<{ value: T, etag: string }>} o corpo e a etiqueta da versão que ele descreve
 * @throws {ApiError} veja {@link send}; também `client.unexpected_response` quando a resposta não
 *   traz um `ETag` forte, porque a próxima alteração nunca poderia ser aceita
 */
export async function requestVersioned(resource, options) {
  const { data, etag } = await exchange(`${API_BASE_PATH}${resource}`, options, {
    versioned: true,
  });
  return { value: /** @type {T} */ (data), etag: /** @type {string} */ (etag) };
}

/**
 * Acrescenta parâmetros de consulta a um caminho de recurso.
 *
 * Os valores são codificados por `URLSearchParams`, nunca concatenados: um termo de busca ou um
 * cursor não consegue acrescentar um parâmetro próprio nem mudar o caminho. Valores ausentes
 * (`undefined`, `null`, texto vazio) ficam de fora: para a API, um filtro ausente e um vazio são
 * requisições diferentes.
 *
 * @param {string} resource caminho sob a base da API, sem query string
 * @param {Record<string, string | number | boolean | null | undefined>} parameters
 * @returns {string} o recurso seguido da sua query string, quando há algum parâmetro
 */
export function withQuery(resource, parameters) {
  const query = new URLSearchParams();
  for (const [name, value] of Object.entries(parameters)) {
    if (value !== undefined && value !== null && value !== '') {
      query.set(name, String(value));
    }
  }
  const text = query.toString();
  return text ? `${resource}?${text}` : resource;
}

/**
 * Valida a requisição, envia e aplica as duas reações que pertencem a toda chamada: a única
 * repetição depois de uma recusa de CSRF e o anúncio de uma sessão perdida.
 *
 * @param {string} path caminho absoluto nesta origem
 * @param {RequestOptions} [options]
 * @param {object} [expectation]
 * @param {boolean} [expectation.versioned] a resposta precisa trazer um `ETag` forte
 * @returns {Promise<{ data: unknown, etag: string | null }>}
 */
async function exchange(path, options = {}, { versioned = false } = {}) {
  const {
    method: givenMethod = 'GET',
    body,
    headers = {},
    signal,
    ifMatch,
    idempotencyKey,
    timeoutMs = DEFAULT_TIMEOUT_MS,
    announceSessionLoss = true,
  } = options;
  if (!isPathOfThisOrigin(path)) {
    throw new TypeError('The HTTP client only calls paths of this origin');
  }
  // Cancelada antes de ser enviada: nada sai do navegador, nem a leitura que busca um token CSRF.
  signal?.throwIfAborted();
  // O `fetch` só normaliza a caixa de alguns métodos; `patch` seria enviado como está escrito e
  // recusado.
  const method = givenMethod.toUpperCase();
  const write = !SAFE_METHODS.has(method);

  const requestHeaders = { Accept: 'application/json', ...headers };
  if (body !== undefined) {
    requestHeaders['Content-Type'] = 'application/json';
  }
  if (ifMatch !== undefined) {
    if (!write || typeof ifMatch !== 'string' || !STRONG_ENTITY_TAG.test(ifMatch)) {
      throw new TypeError(
        'ifMatch takes the ETag of a read, unchanged, on a state-changing request',
      );
    }
    requestHeaders['If-Match'] = ifMatch;
  }
  if (idempotencyKey !== undefined) {
    if (!write || typeof idempotencyKey !== 'string' || !IDEMPOTENCY_KEY.test(idempotencyKey)) {
      throw new TypeError(
        'idempotencyKey takes a key of idempotency.js on a state-changing request',
      );
    }
    requestHeaders['Idempotency-Key'] = idempotencyKey;
  }

  const prepared = {
    method,
    write,
    headers: requestHeaders,
    body: body === undefined ? undefined : JSON.stringify(body),
    signal,
    timeoutMs,
    versioned,
  };
  try {
    try {
      return await attempt(path, prepared, { renewCsrfToken: false });
    } catch (error) {
      if (!(write && error instanceof ApiError && error.code === CSRF_REJECTED_CODE)) {
        throw error;
      }
      // Recusada antes de qualquer controller executar: esta ainda é a primeira vez que a alteração
      // é tentada.
      return await attempt(path, prepared, { renewCsrfToken: true });
    }
  } catch (error) {
    if (announceSessionLoss && error instanceof ApiError && error.status === 401) {
      for (const listener of sessionLossListeners) {
        listener(error);
      }
      // Diz a um componente se a página já está reagindo, para a pessoa ser avisada uma vez: pela
      // página, quando ela escuta; pelo componente, quando ninguém escuta.
      error.sessionLossAnnounced = sessionLossListeners.size > 0;
    }
    throw error;
  }
}

/**
 * Envia uma vez a requisição preparada e lê a resposta, dentro do limite de tempo.
 *
 * A ordem importa: o cronômetro começa antes de o token CSRF ser obtido, porque obtê-lo pode ser
 * ele mesmo uma requisição, e só é desligado depois de o corpo ser lido, porque um corpo pode
 * travar tanto quanto os cabeçalhos.
 *
 * @param {string} path caminho absoluto nesta origem
 * @param {object} prepared a requisição validada (veja {@link exchange})
 * @param {object} csrf
 * @param {boolean} csrf.renewCsrfToken lê a sessão de novo antes de enviar, mesmo com um token
 *   presente: o anterior acabou de ser recusado
 * @returns {Promise<{ data: unknown, etag: string | null }>}
 */
async function attempt(path, prepared, { renewCsrfToken }) {
  const { method, write, headers, body, signal, timeoutMs, versioned } = prepared;
  const timeout = new AbortController();
  const timer = setTimeout(() => timeout.abort(), timeoutMs);
  const linked = anySignal([signal, timeout.signal]);

  /**
   * O que encerrou a espera, se algo a encerrou. O cancelamento de quem chamou vem primeiro: quem
   * cancelou não quer saber que a requisição também teria passado do limite de tempo.
   */
  const interruption = () => {
    if (signal?.aborted) {
      return signal.reason;
    }
    return timeout.signal.aborted ? timeoutError({ write }) : null;
  };

  try {
    const requestHeaders = { ...headers };
    if (write) {
      const token = await csrfToken({ renew: renewCsrfToken, signal: linked.signal });
      if (token) {
        requestHeaders[CSRF_HEADER] = token;
      }
    }

    let response;
    try {
      response = await fetch(path, {
        method,
        credentials: 'same-origin',
        headers: requestHeaders,
        body,
        signal: linked.signal,
      });
    } catch {
      throw interruption() ?? networkError({ write });
    }

    if (!response.ok) {
      const error = await toApiError(response, { write, bodiless: method === 'HEAD' });
      // Uma requisição cancelada enquanto o seu erro era lido foi cancelada, não recusada.
      if (signal?.aborted) {
        throw signal.reason;
      }
      throw error;
    }

    const etag = response.headers.get('ETag');
    if (versioned && !(etag !== null && STRONG_ENTITY_TAG.test(etag))) {
      throw unreadableBodyError(response, { write });
    }
    // O `HEAD` pede só os cabeçalhos, e o `204` não tem corpo por definição. Qualquer outro sucesso
    // traz um corpo; vazio, ele não é legível, e a leitura abaixo falha como deve.
    if (method === 'HEAD' || response.status === 204) {
      return { data: null, etag };
    }
    try {
      return { data: await response.json(), etag };
    } catch {
      // O corpo é lido depois dos cabeçalhos: um cancelamento ou o limite de tempo ainda pode
      // chegar aqui.
      throw interruption() ?? unreadableBodyError(response, { write });
    }
  } finally {
    clearTimeout(timer);
    linked.release();
  }
}

/**
 * Se um destino é um caminho desta aplicação.
 *
 * A resposta vem de resolver o valor como o navegador vai resolver, e não da grafia dele: `//host`,
 * `/\host` e um caminho com uma tabulação ou uma quebra de linha depois da primeira barra começam
 * todos com uma barra e levam todos a outro servidor, para onde uma requisição que altera algo
 * levaria o token CSRF.
 *
 * @param {string} path o destino dado a {@link send}
 * @returns {boolean} true quando a requisição fica na origem da página
 */
function isPathOfThisOrigin(path) {
  if (typeof path !== 'string' || !path.startsWith('/')) {
    return false;
  }
  try {
    return new URL(path, window.location.href).origin === window.location.origin;
  } catch {
    return false;
  }
}

/**
 * O token CSRF de uma requisição que altera algo.
 *
 * O backend emite o cookie na primeira resposta a este navegador. Uma página que altera algo antes
 * de ler qualquer coisa ainda não tem cookie; por isso uma leitura inofensiva é feita antes, e o
 * resultado dela não importa (sem sessão, ela responde 401 e emite o token do mesmo jeito). A mesma
 * leitura é feita quando o token acabou de ser recusado, para receber o atual. Se o token continuar
 * faltando, a requisição segue sem ele e o backend a recusa (`403 auth.csrf_rejected`), o que quem
 * chamou vê como qualquer outro erro.
 *
 * @param {object} options
 * @param {boolean} options.renew lê a sessão mesmo com um token presente
 * @param {AbortSignal} options.signal o cancelamento e o limite de tempo da requisição
 * @returns {Promise<string | null>} o token, ou null quando o backend não emitiu nenhum
 */
async function csrfToken({ renew, signal }) {
  const present = readCsrfToken();
  if (present && !renew) {
    return present;
  }
  try {
    await fetch(`${API_BASE_PATH}/session`, {
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
      signal,
    });
  } catch {
    // Sem rede ou cancelada: a requisição que altera algo, que vem a seguir, falha pelo mesmo
    // motivo.
  }
  return readCsrfToken();
}
