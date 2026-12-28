/**
 * The usage of the plan of an organization.
 *
 * Backend contract (openapi/nexus-api.yaml): `GET
 * /app/api/v1/organizations/{tenantId}/usage`, answered to every role of the organization. It has
 * the plan in force, its limit of active projects and how many are in use; nothing financial.
 *
 * Shared because three pages read it: the projects of the organization and its overview, which show
 * the same card (plan-usage.js), and the page of the plan.
 */

/**
 * @typedef {object} Usage
 * @property {'FREE' | 'PRO'} plan the plan whose limit is in force now
 * @property {number} activeProjectLimit how many active projects the plan allows
 * @property {number} activeProjects how many active projects the organization has
 * @property {number} slotsLeft how many more can be created; zero at or above the limit
 * @property {boolean} overLimit true when a plan that ended left more active projects than the
 *   plan in force allows
 * @property {string} asOf instant the numbers were read
 */

/**
 * Reads the usage of the plan of the organization.
 *
 * @param {import('./organization-scope.js').OrganizationScope} scope the organization on screen
 * @param {{ signal?: AbortSignal }} [options] `signal` cancels the request when aborted
 * @returns {Promise<Usage>} the usage as answered; whoever draws it checks its numbers
 * @throws {import('./problem.js').ApiError} a refusal of the organization or a failure of the
 *   service
 */
export async function readUsage(scope, { signal } = {}) {
  return /** @type {Usage} */ (await scope.request('/usage', { signal }));
}

/**
 * Whether an answer has the plan, the numbers and the situation a page writes. Anything else is not
 * drawn: "undefined de undefined", or an excess that nobody is told about, would be worse than
 * saying that the usage could not be read.
 *
 * @param {unknown} usage what the API answered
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
