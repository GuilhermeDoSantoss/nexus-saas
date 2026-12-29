/**
 * What each plan offers, as the pages present it.
 *
 * The only place of the scripts where the numbers of the plans are written. They describe the
 * offer to a person; they decide nothing. The limit in force of an organization, and whether a
 * project can be created, come from the backend on every request (`GET /usage`, and the refusal of
 * the creation), which reads its own catalog. The price is never sent anywhere: what is charged
 * is calculated by the backend.
 *
 * The API has no route that answers the catalog, so the numbers are written here too: the ones
 * the product owner approved for development and homologation (decision GOV-38). Tests keep the
 * copies equal: the landing page, which is a static document, against this file
 * (tests/unit/product-facts.test.js), and this file against the catalog the backend stores, with
 * its limits, its price and its period (PlanCatalogIntegrationTest, which reads this file as it is
 * written: one plan per line, with the three numbers in this order).
 */

/**
 * @typedef {object} PlanOffer
 * @property {number} activeProjectLimit how many active projects the plan allows
 * @property {number} priceInCents what one period costs, in cents of real; zero for a free plan
 * @property {number | null} periodInDays how long what was paid for lasts; null for a plan with no
 *   end
 */

/** @type {Readonly<Record<'FREE' | 'PRO', Readonly<PlanOffer>>>} */
export const PLANS = Object.freeze({
  FREE: Object.freeze({ activeProjectLimit: 5, priceInCents: 0, periodInDays: null }),
  PRO: Object.freeze({ activeProjectLimit: 50, priceInCents: 4990, periodInDays: 30 }),
});
