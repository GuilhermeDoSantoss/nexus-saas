/**
 * What the page of the plan reads: the plan in force with its period, and the usage of its limit.
 *
 * Backend contract (openapi/nexus-api.yaml), both answered to every role of the organization and
 * neither with anything financial (no price, payment or reference of a provider):
 *
 *   GET /app/api/v1/organizations/{tenantId}/subscription   the plan, and the start and the end of
 *                                                           a PRO period; `period` is null on FREE
 *   GET /app/api/v1/organizations/{tenantId}/usage          shared with other pages
 *                                                           (shared/api/plan-usage-api.js)
 *
 * The backend derives both from one use case and one rule, but they are two requests: a PRO period
 * that ends between them is answered as PRO by one and as FREE by the other. The page must not
 * show a plan next to the limit of another one, so whoever reads them here gets the pair, and
 * {@link isPlanStatus} refuses a pair that disagrees.
 */
import { isUsage, readUsage } from '../../shared/api/plan-usage-api.js';
import { formatDateTime } from '../../shared/utils/dates.js';

/**
 * @typedef {object} Subscription
 * @property {'FREE' | 'PRO'} plan the plan in force now
 * @property {{ startsAt: string, endsAt: string } | null} period the paid period in force, as
 *   instants; null on FREE, which has no end
 * @property {string} asOf instant the plan was read
 */

/**
 * @typedef {object} PlanStatus
 * @property {Subscription} subscription the plan in force and its period
 * @property {import('../../shared/api/plan-usage-api.js').Usage} usage the usage of its limit
 */

/**
 * Reads the plan in force and its usage.
 *
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} scope the
 *   organization on screen
 * @param {{ signal?: AbortSignal }} [options] `signal` cancels both requests when aborted
 * @returns {Promise<PlanStatus>} the two answers; whoever draws them checks them
 * @throws {import('../../shared/api/problem.js').ApiError} the refusal or the failure of either
 */
export async function readPlanStatus(scope, { signal } = {}) {
  const [subscription, usage] = await Promise.all([
    /** @type {Promise<Subscription>} */ (scope.request('/subscription', { signal })),
    readUsage(scope, { signal }),
  ]);
  return { subscription, usage };
}

/**
 * Whether a subscription says everything the page writes: FREE without a period, or any other plan
 * with the two ends of its period. Which plans exist is not decided here: the plan must be the one
 * of the usage, and {@link isUsage} knows them.
 *
 * @param {unknown} subscription what the API answered
 * @returns {subscription is Subscription}
 */
function isSubscription(subscription) {
  const { plan, period } = /** @type {Record<string, any>} */ (subscription ?? {});
  if (plan === 'FREE') {
    return period === null;
  }
  return formatDateTime(period?.startsAt) !== null && formatDateTime(period?.endsAt) !== null;
}

/**
 * Whether the two answers are complete and about the same plan. A pair that is not is shown as a
 * failure to read, with a way to read again: a second attempt after a period ended finds both
 * answers on the same side of it.
 *
 * @param {unknown} status what {@link readPlanStatus} read
 * @returns {status is PlanStatus}
 */
export function isPlanStatus(status) {
  const { subscription, usage } = /** @type {Record<string, any>} */ (status ?? {});
  return isSubscription(subscription) && isUsage(usage) && subscription.plan === usage.plan;
}
