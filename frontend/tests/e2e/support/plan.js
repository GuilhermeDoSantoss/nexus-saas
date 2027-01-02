/**
 * As respostas simuladas do backend para a página do plano de uma organização: o plano em vigor com
 * o período dele, o consumo do limite e os pagamentos, com a forma e as recusas do contrato
 * (openapi/nexus-api.yaml).
 *
 * As situações são aquelas por que uma organização de verdade passa. Em cada uma, o plano e o
 * consumo concordam entre si, porque o backend tira os dois da mesma regra.
 */

/** O começo e o fim do período PRO das situações, com trinta dias entre eles. */
export const PERIOD = { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' };

/** A hora do servidor em todas as respostas. */
export const READ_AT = '2027-01-20T12:00:00Z';

/** As duas respostas para um plano, um limite e um número de projetos ativos. */
function status(plan, activeProjectLimit, activeProjects) {
  return {
    subscription: { plan, period: plan === 'PRO' ? PERIOD : null, asOf: READ_AT },
    usage: {
      plan,
      activeProjectLimit,
      activeProjects,
      slotsLeft: Math.max(activeProjectLimit - activeProjects, 0),
      overLimit: activeProjects > activeProjectLimit,
      asOf: READ_AT,
    },
  };
}

/** FREE com vagas. Os três números são diferentes, para dois deles trocados não passarem. */
export const FREE_WITH_ROOM = status('FREE', 5, 2);

/** FREE sem nenhuma vaga: é permitido, e não está acima do limite. */
export const FREE_FULL = status('FREE', 5, 5);

/** FREE depois de um período PRO que terminou com mais projetos ativos do que o FREE permite. */
export const FREE_ABOVE_THE_LIMIT = status('FREE', 5, 12);

/** PRO em vigor. */
export const PRO_IN_FORCE = status('PRO', 50, 12);

/** O histórico de quem nunca contratou. */
const NO_PAYMENTS = { items: [], nextCursor: null };

/**
 * Responde às leituras da página do plano.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId a organização
 * @param {{ subscription?: object, usage?: object, payments?: object }} [answers] o corpo de cada
 *   leitura, ou o que `route.fulfill` recebe para uma recusa (`problem`); por padrão, FREE com
 *   vagas e nenhum pagamento
 * @returns {Promise<{ subscription: object, usage: object, payments: object, requests: string[] }>}
 *   as respostas, que um teste pode trocar com a página aberta, e as leituras que chegaram, como
 *   método e caminho dentro da organização
 */
export async function simulatePlan(page, tenantId, answers = {}) {
  const plan = {
    ...FREE_WITH_ROOM,
    payments: NO_PAYMENTS,
    ...answers,
    /** @type {string[]} */ requests: [],
  };
  await page.route(`**/app/api/v1/organizations/${tenantId}/*`, (route) => {
    const resource = new URL(route.request().url()).pathname.split('/').at(-1);
    plan.requests.push(`${route.request().method()} ${resource}`);
    // A página não tem outra leitura: qualquer outra seria uma requisição que ela não deve fazer.
    const answer = {
      subscription: plan.subscription,
      usage: plan.usage,
      payments: plan.payments,
    }[resource];
    if (!answer) {
      throw new Error(`The page of the plan asked for ${resource}`);
    }
    return route.fulfill(typeof answer.status === 'number' ? answer : { json: answer });
  });
  return plan;
}
