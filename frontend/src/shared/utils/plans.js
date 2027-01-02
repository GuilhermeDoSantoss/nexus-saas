/**
 * O que cada plano oferece, como as páginas o apresentam.
 *
 * O único lugar dos scripts em que os números dos planos são escritos. Eles descrevem a oferta a
 * uma pessoa e não decidem nada. O limite em vigor de uma organização, e se um projeto pode ser
 * criado, vêm do backend a cada requisição (`GET /usage`, e a recusa da criação), que lê o próprio
 * catálogo. O preço nunca é enviado a lugar nenhum: quem calcula o que é cobrado é o backend.
 *
 * A API não tem uma rota que responda o catálogo, e por isso os números também são escritos aqui:
 * os que o responsável pelo produto aprovou para desenvolvimento e homologação (decisão GOV-38).
 * Testes mantêm as cópias iguais: a landing page, que é um documento estático, contra este arquivo
 * (tests/unit/product-facts.test.js), e este arquivo contra o catálogo que o backend guarda, com os
 * limites, o preço e o período (PlanCatalogIntegrationTest, que lê este arquivo como ele está
 * escrito: um plano por linha, com os três números nesta ordem).
 */

/**
 * @typedef {object} PlanOffer
 * @property {number} activeProjectLimit quantos projetos ativos o plano permite
 * @property {number} priceInCents quanto custa um período, em centavos de real; zero para um plano
 *   sem custo
 * @property {number | null} periodInDays quanto dura o que foi pago; null para um plano sem fim
 */

/** @type {Readonly<Record<'FREE' | 'PRO', Readonly<PlanOffer>>>} */
export const PLANS = Object.freeze({
  FREE: Object.freeze({ activeProjectLimit: 5, priceInCents: 0, periodInDays: null }),
  PRO: Object.freeze({ activeProjectLimit: 50, priceInCents: 4990, periodInDays: 30 }),
});
