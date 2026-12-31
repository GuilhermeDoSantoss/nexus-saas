/**
 * Uma organização simulada que pode mudar de nome, com as requisições condicionais do contrato
 * (openapi/nexus-api.yaml).
 *
 * Ela guarda estado, porque a tela depende disso: a etiqueta nomeia a versão e o papel da pessoa,
 * uma mudança é recusada com `412` quando a versão não é mais a nomeada, e um nome igual ao atual
 * não muda nada. Quem pode mudar o nome é julgado antes, como no backend: quem perdeu o papel é
 * recusado com `403`, qualquer que seja a versão.
 */
import { problem } from './backend.js';

/**
 * Inicia a organização simulada.
 *
 * @param {import('@playwright/test').Page} page
 * @param {{ id: string, name: string, slug: string, status: string, role: string }} organization
 * @returns {Promise<{ organization: object, version: number, requests: Array<{ method: string,
 *   body: unknown, ifMatch: string | null, csrf: string | null }>, changes: () => Array<{ method:
 *   string, body: unknown, ifMatch: string | null, csrf: string | null }>, renamedElsewhere: (name:
 *   string) => void, roleChangedElsewhere: (role: string) => void, refuseNext: (method: string,
 *   answer: object) => void, loseNext: (method: string, options: { applied: boolean }) => void,
 *   hold: (method: string) => { release: () => void }, }>} o estado, o que foi pedido, o que outra
 *   pessoa fez nesse meio tempo, e três jeitos de moldar a próxima resposta: uma recusa; uma
 *   resposta que se perde, com a mudança gravada (`applied`) ou não; e uma que espera até o teste
 *   liberá-la
 */
export async function simulateSettings(page, organization) {
  /** @type {Array<{ method: string, answer?: object, wait?: Promise<void>, lost?: boolean, applied?: boolean }>} */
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
      // A versão da organização fica: a etiqueta muda porque leva o papel.
      settings.organization.role = role;
    },
    refuseNext: (method, answer) => void overrides.push({ method, answer }),
    loseNext: (method, { applied }) => void overrides.push({ method, lost: true, applied }),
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

  /** A mudança de nome, na ordem em que o backend a julga. */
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
    if (override?.lost && !override.applied) {
      await route.abort('connectionreset');
      return;
    }
    const answer = override?.answer ?? (request.method === 'PATCH' ? rename(request) : current());
    if (override?.lost) {
      await route.abort('connectionreset');
      return;
    }
    await override?.wait;
    await route.fulfill(answer).catch(() => {});
  });
  return settings;
}
