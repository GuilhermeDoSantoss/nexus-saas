/**
 * Simulated backend answers for the page of the plan of an organization: the plan in force with
 * its period and the usage of its limit, with the shapes and the refusals of the contract
 * (openapi/nexus-api.yaml).
 *
 * The situations are the ones a real organization goes through, each a pair of answers that agree
 * with each other, as the backend derives both from one rule.
 */

/** The start and the end of the PRO period of the fixtures, thirty days apart. */
export const PERIOD = { startsAt: '2027-01-12T14:03:00Z', endsAt: '2027-02-11T14:03:00Z' };

const READ_AT = '2027-01-20T12:00:00Z';

/** The two answers for a plan, a limit and a number of active projects. */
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

/** FREE with slots left. The three numbers differ, so two of them exchanged cannot pass. */
export const FREE_WITH_ROOM = status('FREE', 5, 2);

/** FREE with no slot left: allowed, and not above the limit. */
export const FREE_FULL = status('FREE', 5, 5);

/** FREE after a PRO period that ended with more active projects than FREE allows. */
export const FREE_ABOVE_THE_LIMIT = status('FREE', 5, 12);

/** PRO in force. */
export const PRO_IN_FORCE = status('PRO', 50, 12);

/**
 * Answers the two readings of the page of the plan.
 *
 * @param {import('@playwright/test').Page} page
 * @param {string} tenantId the organization
 * @param {{ subscription?: object, usage?: object }} [answers] a body for each reading, or what
 *   `route.fulfill` receives for a refusal (`problem`); FREE with slots left by default
 * @returns {Promise<{ subscription: object, usage: object, requests: string[] }>} the answers,
 *   which a test may replace while the page is open, and the readings that arrived, as method and
 *   path inside the organization
 */
export async function simulatePlan(page, tenantId, answers = {}) {
  const plan = { ...FREE_WITH_ROOM, ...answers, /** @type {string[]} */ requests: [] };
  await page.route(`**/app/api/v1/organizations/${tenantId}/*`, (route) => {
    const resource = new URL(route.request().url()).pathname.split('/').at(-1);
    plan.requests.push(`${route.request().method()} ${resource}`);
    // The page has no other reading: anything else would be a request it should not make.
    const answer = { subscription: plan.subscription, usage: plan.usage }[resource];
    if (!answer) {
      throw new Error(`The page of the plan asked for ${resource}`);
    }
    return route.fulfill(typeof answer.status === 'number' ? answer : { json: answer });
  });
  return plan;
}
