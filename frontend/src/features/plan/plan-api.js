/**
 * O que a página do plano lê: o plano em vigor com o seu período, e o consumo do limite dele.
 *
 * Os dois vêm de leituras compartilhadas com outras telas (shared/api/subscription-api.js e
 * shared/api/plan-usage-api.js), respondidas a todo papel da organização.
 *
 * O backend tira os dois de um só caso de uso e de uma só regra, mas são duas requisições: um
 * período PRO que termina entre elas é respondido como PRO por uma e como FREE pela outra. A página
 * não pode mostrar um plano ao lado do limite de outro. Por isso quem lê aqui recebe o par, e
 * {@link isPlanStatus} recusa um par que não concorda.
 */
import { isUsage, readUsage } from '../../shared/api/plan-usage-api.js';
import { isSubscription, readSubscription } from '../../shared/api/subscription-api.js';

/**
 * @typedef {object} PlanStatus
 * @property {import('../../shared/api/subscription-api.js').Subscription} subscription o plano em
 *   vigor e o seu período
 * @property {import('../../shared/api/plan-usage-api.js').Usage} usage o consumo do limite dele
 */

/**
 * Lê o plano em vigor e o seu consumo.
 *
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} scope a organização
 *   na tela
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela as duas requisições
 * @returns {Promise<{ subscription: unknown, usage: unknown }>} as duas respostas; quem as desenha
 *   confere antes com {@link isPlanStatus}
 * @throws {import('../../shared/api/problem.js').ApiError} a recusa ou a falha de qualquer uma
 */
export async function readPlanStatus(scope, { signal } = {}) {
  const [subscription, usage] = await Promise.all([
    readSubscription(scope, { signal }),
    readUsage(scope, { signal }),
  ]);
  return { subscription, usage };
}

/**
 * Se as duas respostas estão completas e falam do mesmo plano. Um par que não está é mostrado como
 * falha de leitura, com um jeito de ler de novo: uma segunda tentativa depois do fim de um período
 * encontra as duas respostas do mesmo lado dele.
 *
 * @param {unknown} status o que {@link readPlanStatus} leu
 * @returns {status is PlanStatus}
 */
export function isPlanStatus(status) {
  const { subscription, usage } = /** @type {Record<string, any>} */ (status ?? {});
  return isSubscription(subscription) && isUsage(usage) && subscription.plan === usage.plan;
}
