/**
 * O uso do plano de uma organização.
 *
 * Contrato do backend (openapi/nexus-api.yaml): `GET /app/api/v1/organizations/{tenantId}/usage`,
 * respondido a todos os papéis da organização. Traz o plano em vigor, o limite de projetos ativos e
 * quantos estão em uso; nada financeiro.
 *
 * Compartilhado porque três páginas o leem: os projetos da organização e a visão geral dela, que
 * mostram o mesmo cartão (plan-usage.js), e a página do plano.
 */

/**
 * @typedef {object} Usage
 * @property {'FREE' | 'PRO'} plan o plano cujo limite vale agora
 * @property {number} activeProjectLimit quantos projetos ativos o plano permite
 * @property {number} activeProjects quantos projetos ativos a organização tem
 * @property {number} slotsLeft quantos mais podem ser criados; zero no limite ou acima dele
 * @property {boolean} overLimit true quando um plano que terminou deixou mais projetos ativos do
 *   que o plano em vigor permite
 * @property {string} asOf o instante em que os números foram lidos
 */

/**
 * Lê o uso do plano da organização.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope a organização na tela
 * @param {{ signal?: AbortSignal }} [options] `signal` cancela a requisição quando abortado
 * @returns {Promise<Usage>} o uso como foi respondido; quem o desenha confere os números
 * @throws {import('./problem.js').ApiError} uma recusa da organização ou uma falha do serviço
 */
export async function readUsage(scope, { signal } = {}) {
  return /** @type {Usage} */ (await scope.request('/usage', { signal }));
}

/**
 * Diz se uma resposta tem o plano, os números e a situação que uma página escreve. Qualquer outra
 * coisa não é desenhada: "undefined de undefined", ou um excesso de que ninguém é avisado, seria
 * pior do que dizer que o uso não pôde ser lido.
 *
 * @param {unknown} usage o que a API respondeu
 * @returns {usage is Usage}
 */
export function isUsage(usage) {
  const {
    plan,
    activeProjectLimit,
    activeProjects: active,
    slotsLeft,
    overLimit,
  } = /** @type {Record<string, unknown>} */ (usage ?? {});
  return (
    (plan === 'FREE' || plan === 'PRO') &&
    Number.isInteger(activeProjectLimit) &&
    Number.isInteger(active) &&
    Number.isInteger(slotsLeft) &&
    typeof overLimit === 'boolean'
  );
}
