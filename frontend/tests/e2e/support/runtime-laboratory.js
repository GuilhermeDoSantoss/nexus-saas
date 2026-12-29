/**
 * The organization in which the runtime scenarios of projects and of tasks happen: owned by
 * Bruno, with Carla as its member.
 *
 * It is created by the first run on an environment and found again by its identifier prefix on
 * later runs, so a run does not spend the limit of creations the application allows a person;
 * besides it, Bruno creates only the one of each run of the purchase of a plan
 * (../runtime/payments.spec.js), because this one has to stay on FREE. A project is never deleted,
 * so each run leaves its projects archived, where they do not count in the plan: the organization
 * grows by a few archived projects per run, which is its nature. A run that was interrupted is put
 * right by the next one, through the contract, before its first scenario.
 */
import { expect } from '@playwright/test';
import {
  archiveProject,
  changeMemberRole,
  createOrganizationWithinLimit,
  issueInvitation,
  listMembers,
  listOrganizations,
  listProjects,
} from './runtime-api.js';
import { CARLA, signIn } from './sign-in.js';

/** The identifier prefix of the organization, on every run. */
const LABORATORY_SLUG = 'laboratorio-de-projetos-';

/** Why a scenario is skipped when there is no organization to run it in. */
export const LIMIT_SPENT =
  'No organization of an earlier run exists, and the creation limit of this person is spent.';

/**
 * The organization of these scenarios: the one a previous run created, or a new one.
 *
 * The creation limit is a production value no test relaxes: a first run that finds it spent
 * reports its scenarios as skipped, never as passed.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {string} run what distinguishes the data of this run from the data of every other
 * @returns {Promise<{ id: string, name: string } | null>} null when there is none and the
 *   application does not let this person create one now
 */
export async function laboratory(page, run) {
  const existing = (await listOrganizations(page)).find(
    ({ slug, role, status }) =>
      slug.startsWith(LABORATORY_SLUG) && role === 'OWNER' && status === 'ACTIVE',
  );
  return (
    existing ??
    createOrganizationWithinLimit(page, {
      name: 'Laboratório de Projetos',
      slug: `${LABORATORY_SLUG}${run}`,
    })
  );
}

/**
 * The active projects of the organization, as the application lists them.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {string} tenantId the organization
 * @returns {Promise<Array<{ id: string, name: string, status: string }>>}
 */
export async function activeProjects(page, tenantId) {
  return (await listProjects(page, tenantId)).filter(({ status }) => status === 'ACTIVE');
}

/**
 * Puts the organization as a run should find it: no active project, so the whole plan is free.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {string} tenantId the organization
 * @returns {Promise<void>}
 */
export async function leaveAsFound(page, tenantId) {
  for (const { id } of await activeProjects(page, tenantId)) {
    await archiveProject(page, tenantId, id);
  }
}

/**
 * Makes Carla a member of the organization with the role of Membro, unless she already is.
 *
 * She accepts on the invitation page with her own account, as any invited person does: the
 * application only lets the person an invitation was sent to accept it. A scenario that gives
 * her another role gives this one back; a run interrupted in between is put right here.
 *
 * @param {import('@playwright/test').Page} page a page signed in as Bruno
 * @param {import('@playwright/test').Browser} browser where Carla's own session is opened
 * @param {string} tenantId the organization
 * @returns {Promise<string>} the identifier of Carla in the application
 */
export async function withCarlaAsMember(page, browser, tenantId) {
  const carlaAmong = async () =>
    (await listMembers(page, tenantId)).find(({ displayName }) => displayName === CARLA.name);
  const member = await carlaAmong();
  if (member) {
    if (member.role !== 'MEMBER') {
      await changeMemberRole(page, tenantId, member.identityId, 'MEMBER');
    }
    return member.identityId;
  }
  const token = await issueInvitation(page, tenantId, { email: CARLA.email, role: 'MEMBER' });
  const carlas = await browser.newContext();
  try {
    const carla = await carlas.newPage();
    await signIn(carla, CARLA);
    await carla.goto(`/invitation#token=${token}`);
    await carla.getByRole('button', { name: 'Aceitar convite' }).click();
    await expect(carla).toHaveURL(`/overview?organization=${tenantId}`);
  } finally {
    await carlas.close();
  }
  const accepted = await carlaAmong();
  expect(accepted, 'who accepted the invitation is a member').toBeDefined();
  return accepted.identityId;
}
