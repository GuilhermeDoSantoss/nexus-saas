/**
 * O plano em vigor de uma organização.
 *
 * Contrato do backend (openapi/nexus-api.yaml), respondido a todo papel da organização e sem nada
 * financeiro (nenhum preço, pagamento ou referência do provedor):
 *
 *   GET /app/api/v1/organizations/{tenantId}/subscription   o plano, e o começo e o fim de um
 *                                                           período PRO; `period` é null no FREE
 *
 * Fica na camada comum porque duas telas o leem: a página do plano, junto com o consumo, e a
 * contratação, que precisa saber se já há um período em vigor.
 */
import { formatDateTime } from '../utils/dates.js';

/**
 * @typedef {object} Subscription
 * @property {'FREE' | 'PRO'} plan o plano em vigor agora
 * @property {{ startsAt: string, endsAt: string } | null} period o período pago em vigor, em
 *   instantes; null no FREE, que não tem fim
 * @property {string} asOf instante em que o plano foi lido, no relógio do servidor
 */

/**
 * Lê o plano em vigor.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição
 * @returns {Promise<unknown>} a resposta; quem a desenha confere antes com {@link isSubscription}
 * @throws {import('./problem.js').ApiError} a recusa ou a falha do serviço
 */
export async function readSubscription(scope, { signal } = {}) {
  return scope.request('/subscription', { signal });
}

/**
 * Se uma resposta diz tudo o que a interface escreve: FREE sem período, ou outro plano com as duas
 * pontas do período. Quais planos existem não é decidido aqui: quem precisa confere.
 *
 * @param {unknown} subscription o que a API respondeu
 * @returns {subscription is Subscription}
 */
export function isSubscription(subscription) {
  const { plan, period } = /** @type {Record<string, any>} */ (subscription ?? {});
  if (plan === 'FREE') {
    return period === null;
  }
  return formatDateTime(period?.startsAt) !== null && formatDateTime(period?.endsAt) !== null;
}
