/**
 * The plan of one organization (`/plan?organization=<id>`): which one is in force and until when,
 * how much of it is in use, what each plan offers and who contracts PRO.
 *
 *   the plan and its usage   read from the backend, together (current-plan.js);
 *   FREE and PRO             the comparison and the contracting (plan-comparison.js).
 *
 * Depends on `GET /app/api/v1/session` and `GET /app/api/v1/organizations` (app-page.js) and on
 * `GET /subscription` and `/usage` of the organization (plan-api.js). States:
 *
 *   loading    the skeleton already in the document;
 *   content    the comparison at once, and the plan as it arrives. When it cannot be read, its
 *              region says so and is tried again alone; the comparison stays;
 *   suspended  the organization is named, the suspension is explained, and nothing else is shown;
 *   not found  the address names no organization, or one that is not of this person. The two are
 *              told apart nowhere.
 *
 * Rules that matter when changing this:
 *
 * - Every role reads this page: whoever is refused a creation for lack of a slot must be able to
 *   see why. Contracting is what belongs to the proprietário, here and in the backend.
 * - The page only reads, and nothing on it activates a plan. A PRO period starts from a payment
 *   the backend confirmed, whatever a page or an address says.
 */
import { createOrganizationScope } from '../../shared/api/organization-scope.js';
import { openAppPage, showContent } from '../../shared/components/app-page.js';
import { createOrganizationPageHost } from '../../shared/components/organization-page-host.js';
import {
  organizationNotFound,
  organizationSuspended,
} from '../../shared/components/organization-states.js';
import { organizationInAddress } from '../../shared/utils/app-routes.js';
import { el } from '../../shared/utils/dom.js';
import { createCurrentPlan } from './current-plan.js';
import { createPlanComparison } from './plan-comparison.js';

const content = /** @type {HTMLElement} */ (document.getElementById('plan-content'));
const header = /** @type {HTMLElement} */ (document.getElementById('app-header'));
const navigation = /** @type {HTMLElement} */ (document.getElementById('section-nav'));

/** The title the document has while it names no organization, as plan.html declares it. */
const PAGE_TITLE = document.title;

/**
 * Draws the page for an organization that can be shown.
 *
 * @param {object} context
 * @param {import('../../shared/api/organizations-api.js').MyOrganization} context.organization the
 *   organization on screen, as the backend listed it for this person
 * @param {import('../../shared/api/organization-scope.js').OrganizationScope} context.scope the
 *   scope every request of the page goes through
 * @returns {void}
 */
function showPlan({ organization, scope }) {
  // What the region asks of the page. Declared before it and using it: the functions only run
  // after both exist.
  const page = createOrganizationPageHost({
    content,
    navigation,
    section: 'plan',
    organization,
    pageTitle: PAGE_TITLE,
    // Nothing on this page changes data, so nothing asks for this yet: it is what the contracting
    // will need, and the page host does not exist without it.
    refresh: () => current.refresh(),
    cancel: () => current.cancel(),
  });
  const comparison = createPlanComparison({ role: organization.role });
  const current = createCurrentPlan({
    organization,
    scope,
    page,
    onRead: comparison.showCurrent,
  });

  // The name was typed by whoever created the organization: written as text everywhere.
  document.title = `Plano e consumo · ${organization.name} · Nexus`;
  showContent(
    content,
    el('div', { className: 'nx-page-header' }, [
      el('div', {}, [
        el('p', { className: 'nx-page-header__eyebrow', text: organization.name }),
        el('h1', { className: 'nx-page-header__title', text: 'Plano e consumo' }),
        el('p', {
          className: 'nx-page-header__subtitle',
          text: 'O plano desta organização, quanto dele está em uso e o que cada plano oferece.',
        }),
      ]),
    ]),
    current.element,
    comparison.element,
  );
  current.open();
}

/**
 * Decides which state the page starts in and draws it.
 *
 * The organization and the person's role in it come from the list read when the page opened, so
 * nothing is requested for an address that names no organization of this person or for a
 * suspended one.
 *
 * @param {import('../../shared/api/organizations-api.js').MyOrganization[]} organizations the
 *   person's organizations
 * @param {string | null} organizationId the identifier in the address, already checked for form
 * @returns {void}
 */
function start(organizations, organizationId) {
  const organization = organizations.find((listed) => listed.id === organizationId);
  if (!organization) {
    showContent(content, ...organizationNotFound());
    return;
  }
  if (organization.status === 'SUSPENDED') {
    showContent(content, ...organizationSuspended(organization));
    return;
  }
  const scope = createOrganizationScope(organization.id);
  // Leaving the page closes the scope: nothing in flight is delivered to a page on its way out.
  window.addEventListener('pagehide', () => scope.close(), { once: true });
  showPlan({ organization, scope });
}

const organizationId = organizationInAddress();
const page = await openAppPage({
  header,
  content,
  organizationId,
  navigation,
  section: 'plan',
});
if (page) {
  start(page.organizations, organizationId);
}
