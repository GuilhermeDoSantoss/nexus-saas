/**
 * Where a signed-in person starts, given the organizations they belong to.
 *
 * Kept apart from the page that performs the navigation so the rule can be tested without a
 * browser, and so the rule has one home: it is the product decision of the first-access journey
 * (docs/product/USER_JOURNEYS.md, J1).
 *
 *   no organization           the form that creates one: there is nothing else to show yet;
 *   exactly one, active       that organization, without a stop at a list with a single line;
 *   anything else             the list, where the person chooses. A single organization that is
 *                             suspended also goes to the list, which says that it is suspended and
 *                             what that means, instead of opening a page that only refuses.
 */
import {
  NEW_ORGANIZATION_PATH,
  ORGANIZATIONS_PATH,
  overviewAddress,
} from '../../shared/utils/app-routes.js';

/**
 * Chooses the first page of a signed-in person.
 *
 * @param {Array<import('../../shared/api/organizations-api.js').MyOrganization>} organizations the
 *   person's organizations, as the backend listed them
 * @returns {string} a same-origin address to navigate to
 */
export function startDestination(organizations) {
  if (organizations.length === 0) {
    return NEW_ORGANIZATION_PATH;
  }
  const [only] = organizations;
  if (organizations.length === 1 && only.status === 'ACTIVE') {
    return overviewAddress(only.id);
  }
  return ORGANIZATIONS_PATH;
}
