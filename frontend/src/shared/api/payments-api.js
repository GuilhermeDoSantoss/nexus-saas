/**
 * A contratação do PRO e os pagamentos de uma organização.
 *
 * Contrato do backend (openapi/nexus-api.yaml), só para quem é Proprietário:
 *
 *   GET  /app/api/v1/organizations/{tenantId}/payment-options   por quais meios se pode comprar
 *                                                               agora, e em que ambiente
 *   POST /app/api/v1/organizations/{tenantId}/card-authentications   abre a confirmação do banco,
 *                                                               que o cartão de débito exige
 *   POST /app/api/v1/organizations/{tenantId}/payments          contrata; leva `Idempotency-Key`
 *   GET  /app/api/v1/organizations/{tenantId}/payments          o histórico, do mais recente ao
 *                                                               mais antigo, sem o código do Pix
 *   GET  /app/api/v1/organizations/{tenantId}/payments/{id}     um pagamento, com o código do Pix
 *                                                               enquanto ele pode ser pago
 *
 * Regras que importam ao mudar isto:
 *
 * - A página nunca envia o preço: quem calcula o que é cobrado é o backend.
 * - De um cartão só saem daqui o texto já cifrado, o nome impresso nele e, no débito, o
 *   identificador da confirmação do banco. Os campos do corpo são escolhidos um a um, para que um
 *   objeto com o número do cartão, ou com o endereço de quem paga, passado por engano, não vá
 *   junto.
 * - Uma compra sem resposta não é enviada de novo por conta própria: lê-se o que existe.
 * - Nenhuma resposta daqui ativa o plano. A situação é a que o backend confirmou com o provedor.
 *
 * Fica na camada comum porque duas telas a usam: a contratação e a página do plano.
 */
import { isResourceId } from '../utils/identifiers.js';
import { PAYMENT_METHODS, PAYMENT_STATUSES } from '../utils/payments.js';
import { withQuery } from './http-client.js';
import { resourcePath } from './resource-path.js';

/** @typedef {import('../utils/payments.js').PaymentMethodCode} PaymentMethodCode */
/** @typedef {import('../utils/payments.js').PaymentStatusCode} PaymentStatusCode */

/**
 * O que todo pagamento tem, em qualquer das leituras.
 *
 * @typedef {object} PaymentFacts
 * @property {string} id
 * @property {'PRO'} plan
 * @property {PaymentMethodCode} method
 * @property {PaymentStatusCode} status
 * @property {number} amountCents quanto foi cobrado, em centavos
 * @property {'BRL'} currency
 * @property {number} periodDays quantos dias a compra dá
 * @property {string} createdAt
 * @property {string | null} expiresAt até quando um Pix pode ser pago
 * @property {string | null} confirmedAt
 */

/**
 * @typedef {PaymentFacts & { pixCode: string | null }} Payment um pagamento; `pixCode` é o código
 *   Copia e Cola, presente enquanto o Pix pode ser pago
 */

/**
 * @typedef {PaymentFacts & {
 *   divergences: import('../utils/payments.js').Divergence[],
 *   reversals: import('../utils/payments.js').Reversal[],
 * }} PaymentEntry um pagamento no histórico
 */

/**
 * @typedef {object} PaymentOptions
 * @property {'SIMULATED' | 'SANDBOX' | null} environment onde a compra acontece: no provedor
 *   simulado, ou no ambiente de testes do provedor real. Em nenhum dos dois o dinheiro se move.
 *   Null quando o ambiente não tem provedor, e então não há compra
 * @property {Array<{ method: PaymentMethodCode, cardPublicKey: string | null }>} methods por quais
 *   meios; com a chave, a compra pede um cartão, que a página cifra com ela. Vazio quando não há
 *   compra disponível
 */

/**
 * Um cartão que pode sair da página.
 *
 * @typedef {object} SealedCard
 * @property {string} encrypted o texto cifrado, que só o provedor abre
 * @property {string} holderName o nome impresso nele
 * @property {string} [authenticationId] o identificador da confirmação do banco, no débito
 */

/** Os ambientes que a tela sabe descrever. */
const ENVIRONMENTS = new Set(['SIMULATED', 'SANDBOX']);

/** Pagamentos por página do histórico. */
export const PAYMENTS_PER_PAGE = 10;

const isInstant = (value) => typeof value === 'string' && !Number.isNaN(Date.parse(value));

const isInstantOrNull = (value) => value === null || isInstant(value);

/** Se uma resposta tem o que toda tela escreve de um pagamento. */
function hasPaymentFacts(candidate) {
  const { id, method, status, amountCents, currency, createdAt, expiresAt, confirmedAt } =
    /** @type {Record<string, any>} */ (candidate ?? {});
  return (
    isResourceId(id) &&
    Object.hasOwn(PAYMENT_METHODS, method) &&
    Object.hasOwn(PAYMENT_STATUSES, status) &&
    Number.isInteger(amountCents) &&
    // Só o real é escrito pela interface: outra moeda apareceria com "R$" na frente.
    currency === 'BRL' &&
    isInstant(createdAt) &&
    isInstantOrNull(expiresAt) &&
    isInstantOrNull(confirmedAt)
  );
}

/**
 * Se uma resposta é um pagamento que a tela sabe mostrar.
 *
 * @param {unknown} candidate o que a API respondeu
 * @returns {candidate is Payment}
 */
export function isPayment(candidate) {
  const { pixCode } = /** @type {Record<string, unknown>} */ (candidate ?? {});
  return hasPaymentFacts(candidate) && (pixCode === null || typeof pixCode === 'string');
}

/**
 * Se uma resposta é uma página do histórico.
 *
 * @param {unknown} page o que a API respondeu
 * @returns {page is { items: PaymentEntry[], nextCursor: string | null }}
 */
export function isPaymentPage(page) {
  const { items } = /** @type {Record<string, unknown>} */ (page ?? {});
  return (
    Array.isArray(items) &&
    items.every(
      (item) =>
        hasPaymentFacts(item) && Array.isArray(item.divergences) && Array.isArray(item.reversals),
    )
  );
}

/**
 * Lê por quais meios se pode comprar agora.
 *
 * Um meio que esta versão da página não conhece fica de fora, em vez de derrubar os outros. Já um
 * ambiente desconhecido, ou a falta dele com algum meio oferecido, é uma falha: é o ambiente que
 * diz à pessoa se um cartão verdadeiro pode ser digitado, e na dúvida não se oferece compra
 * nenhuma.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição
 * @returns {Promise<PaymentOptions>}
 * @throws {import('./problem.js').ApiError} a recusa ou a falha do serviço
 * @throws {TypeError} quando a resposta não é a do contrato
 */
export async function readPaymentOptions(scope, { signal } = {}) {
  const { environment, methods } = /** @type {Record<string, any>} */ (
    (await scope.request('/payment-options', { signal })) ?? {}
  );
  const complete =
    Array.isArray(methods) &&
    (ENVIRONMENTS.has(environment) || (environment === null && methods.length === 0)) &&
    methods.every(
      (option) => option?.cardPublicKey === null || typeof option?.cardPublicKey === 'string',
    );
  if (!complete) {
    throw new TypeError('Unexpected payment options');
  }
  return {
    environment,
    methods: methods.filter(({ method }) => Object.hasOwn(PAYMENT_METHODS, method)),
  };
}

/**
 * A confirmação do banco aberta no provedor.
 *
 * @typedef {object} CardAuthentication
 * @property {string} session o que a biblioteca do provedor recebe para conduzi-la; é uma
 *   credencial, e fica só na memória da página
 * @property {string} expiresAt até quando ela vale
 */

/**
 * Abre no provedor a confirmação que o banco faz de um cartão de débito. Não cobra, não grava nada,
 * e pode ser pedida de novo: uma resposta perdida não deixa dúvida nenhuma.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição
 * @returns {Promise<CardAuthentication>}
 * @throws {import('./problem.js').ApiError} a recusa ou a falha do serviço
 * @throws {TypeError} quando a resposta não é a do contrato
 */
export async function openCardAuthentication(scope, { signal } = {}) {
  const { session, expiresAt } = /** @type {Record<string, any>} */ (
    (await scope.request('/card-authentications', { method: 'POST', signal })) ?? {}
  );
  if (typeof session !== 'string' || session === '' || !isInstant(expiresAt)) {
    throw new TypeError('Unexpected card authentication');
  }
  return { session, expiresAt };
}

/**
 * Contrata o PRO.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {object} purchase
 * @param {PaymentMethodCode} purchase.method
 * @param {string} purchase.payerDocument o CPF ou o CNPJ de quem paga
 * @param {SealedCard} [purchase.card] o cartão já cifrado, quando o meio pede um
 * @param {{ idempotencyKey: string }} options a chave desta intenção: a mesma em uma repetição
 * @returns {Promise<unknown>} o pagamento criado, ou o que já existia por este meio; quem o desenha
 *   confere antes com {@link isPayment}
 * @throws {import('./problem.js').ApiError} a recusa, ou uma falha que pode ter deixado a compra
 *   feita (`outcomeUnknown`)
 */
export async function createPayment(scope, { method, payerDocument, card }, { idempotencyKey }) {
  return scope.request('/payments', {
    method: 'POST',
    body: {
      plan: 'PRO',
      method,
      payerDocument,
      ...(card && {
        card: {
          encrypted: card.encrypted,
          holderName: card.holderName,
          ...(card.authenticationId && { authenticationId: card.authenticationId }),
        },
      }),
    },
    idempotencyKey,
  });
}

/**
 * Lê um pagamento. A leitura de um em aberto também adianta a próxima pergunta do backend ao
 * provedor: há alguém esperando por ele.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {string} paymentId
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição
 * @returns {Promise<unknown>} a resposta; quem a desenha confere antes com {@link isPayment}
 * @throws {import('./problem.js').ApiError} `404` para um pagamento que não é desta organização
 */
export async function readPayment(scope, paymentId, { signal } = {}) {
  return scope.request(resourcePath('/payments', paymentId), { signal });
}

/**
 * Lê uma página do histórico, do mais recente ao mais antigo.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {object} [options]
 * @param {string | null} [options.cursor] posição da página; null para a primeira
 * @param {number} [options.limit] pagamentos por página
 * @param {AbortSignal} [options.signal] cancela a requisição
 * @returns {Promise<unknown>} a resposta; quem a desenha confere antes com {@link isPaymentPage}
 * @throws {import('./problem.js').ApiError} `403` para quem não é Proprietário
 */
export async function listPayments(
  scope,
  { cursor = null, limit = PAYMENTS_PER_PAGE, signal } = {},
) {
  return scope.request(withQuery('/payments', { limit, cursor }), { signal });
}
