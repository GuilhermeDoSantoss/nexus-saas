/**
 * A simulated organization that can change its name, with the conditional requests of the contract
 * (openapi/nexus-api.yaml).
 *
 * It keeps state, because the screen relies on it: the tag names the version and the role of the
 * person, a change is refused with `412` when the version is no longer the one named, and a name
 * equal to the current one changes nothing. Who may change the name is judged first, as in the
 * backend: a person who lost the role is refused with `403`, whatever the version.
 */
import { problem } from './backend.js';

/**
 * Starts the simulated organization.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, name: string, slug: string, status: string, role: string }} organization
 * @returns {Promise<{
 *   organization: object,
 *   version: number,
 *   requests: Array<{ method: string, body: unknown, ifMatch: string | null, csrf: string | null }>,
 *   changes: () => Array<{ method: string, body: unknown, ifMatch: string | null, csrf: string | null }>,
 *   renamedElsewhere: (name: string) => void,
 *   roleChangedElsewhere: (role: string) => void,
 *   refuseNext: (method: string, answer: object) => void,
 *   hold: (method: string) => { release: () => void },
 * }>} the state, what was asked, what somebody else did meanwhile, and two ways to shape the next
 *   answer
 */
export async function simulateSettings(page, organization) {
  /** @type {Array<{ method: string, answer?: object, wait?: Promise<void> }>} */
  const overrides = [];
  const settings = {
    organization: { ...organization },
    version: 3,
    requests: [],
    changes: () => settings.requests.filter(({ method }) => method !== 'GET'),
    renamedElsewhere(name) {
      settings.organization.name = name;
      settings.version += 1;
    },
    roleChangedElsewhere(role) {
      // The version of the organization stays: the tag changes because it carries the role.
      settings.organization.role = role;
    },
    refuseNext: (method, answer) => void overrides.push({ method, answer }),
    hold(method) {
      let release = () => {};
      const wait = new Promise((resolve) => {
        release = () => resolve(undefined);
      });
      overrides.push({ method, wait });
      return { release };
    },
  };
  const tag = () => `"${settings.version}.${settings.organization.role}"`;
  const current = () => ({ headers: { ETag: tag() }, json: { ...settings.organization } });

  /** The change of name, in the order the backend judges it. */
  function rename({ body, ifMatch }) {
    if (settings.organization.role !== 'OWNER') {
      return problem(403, 'authorization.permission_denied');
    }
    if (ifMatch === null) {
      return problem(428, 'request.precondition_required');
    }
    if (ifMatch !== tag()) {
      return problem(412, 'organization.version_mismatch');
    }
    if (body.name !== settings.organization.name) {
      settings.renamedElsewhere(body.name);
    }
    return current();
  }

  await page.route(`**/app/api/v1/organizations/${organization.id}`, async (route) => {
    const sent = route.request();
    const request = {
      method: sent.method(),
      body: sent.postDataJSON(),
      ifMatch: (await sent.headerValue('if-match')) ?? null,
      csrf: (await sent.headerValue('x-xsrf-token')) ?? null,
    };
    settings.requests.push(request);
    const next = overrides.findIndex(({ method }) => method === request.method);
    const [override] = next === -1 ? [] : overrides.splice(next, 1);
    const answer = override?.answer ?? (request.method === 'PATCH' ? rename(request) : current());
    await override?.wait;
    await route.fulfill(answer).catch(() => {});
  });
  return settings;
}
