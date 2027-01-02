/**
 * Respostas simuladas do backend para os testes de página.
 *
 * As respostas são dadas dentro do navegador, então nenhuma requisição sai dele e os testes não
 * precisam de infraestrutura. Toda resposta tem a forma que o contrato real define
 * (openapi/nexus-api.yaml): um teste que passa contra uma forma que o backend nunca envia não prova
 * nada.
 */
import { BUILT_PAGES_URL } from './servers.js';

export const SESSION = {
  identityId: '2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a',
  displayName: 'Bruno Lima',
  firstAccess: false,
  // A mesma origem das páginas em teste, para a navegação depois do logout poder ser observada.
  identityProviderLogoutUrl: `${BUILT_PAGES_URL}/?left=provider`,
};

export const CSRF_TOKEN = 'e2e-csrf-token';

/** Uma resposta Problem Details como o backend a escreve. */
export function problem(status, code, correlationId = '0f8fad5b-d9cb-469f-a165-70867728950e') {
  return {
    status,
    contentType: 'application/problem+json',
    headers: { 'X-Correlation-Id': correlationId },
    body: JSON.stringify({
      type: `/problems/${code}`,
      title: 'Problem',
      status,
      code,
      correlationId,
    }),
  };
}

/**
 * Dá ao navegador o cookie de CSRF que o backend emite na primeira resposta da API do navegador.
 *
 * @param {import('@playwright/test').BrowserContext} context
 * @param {string} baseURL
 */
export async function withCsrfCookie(context, baseURL) {
  await context.addCookies([{ name: 'XSRF-TOKEN', value: CSRF_TOKEN, url: baseURL }]);
}

/**
 * Responde a requisição da sessão.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} answer o que `route.fulfill` recebe
 * @returns {Promise<{ count: () => number }>} quantas vezes a sessão foi perguntada
 */
export async function answerSession(page, answer) {
  let requests = 0;
  await page.route('**/app/api/v1/session', (route) => {
    requests += 1;
    return route.fulfill(answer);
  });
  return { count: () => requests };
}

/**
 * Um token com a forma que um link de convite leva (43 caracteres seguros em URL), montado para que
 * nenhum literal dos testes pareça um segredo a um scanner. Ele não nomeia convite em lugar nenhum.
 */
export const INVITATION_TOKEN = 'Ab-_'.repeat(11).slice(0, 43);

export const signedIn = (session = SESSION) => ({ json: session });
export const signedOut = () => problem(401, 'auth.authentication_required');
export const sessionExpired = () => problem(401, 'auth.session_expired');

/**
 * As organizações da pessoa conectada, como `GET /app/api/v1/organizations` as lista: uma de que a
 * pessoa é dona, uma em que gerencia projetos, e uma suspensa.
 */
export const AURORA = {
  id: '7d3c1a52-6f0e-4b8a-9c21-3e5f4a6b7c8d',
  name: 'Estúdio Aurora',
  slug: 'estudio-aurora',
  status: 'ACTIVE',
  role: 'OWNER',
};
export const LUME = {
  id: '1f6b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d',
  name: 'Agência Lume Digital',
  slug: 'agencia-lume-digital',
  status: 'ACTIVE',
  role: 'MANAGER',
};
export const VERTICE = {
  id: '9a8b7c6d-5e4f-4d3c-9b2a-1f0e9d8c7b6a',
  name: 'Vértice Serviços Empresariais',
  slug: 'vertice-servicos',
  status: 'SUSPENDED',
  role: 'VIEWER',
};

/**
 * Responde a lista das organizações da pessoa.
 *
 * Só a leitura é respondida: um `POST` no mesmo caminho é a criação de uma organização, que cada
 * teste responde por conta própria, e um que chega a este tratador reprova o teste em voz alta, em
 * vez de receber uma lista.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object[] | object} answer as organizações a listar, ou o que `route.fulfill` recebe para
 *   uma recusa
 * @returns {Promise<{ count: () => number }>} quantas vezes a lista foi pedida
 */
export async function answerOrganizations(page, answer) {
  let requests = 0;
  await page.route('**/app/api/v1/organizations', (route) => {
    if (route.request().method() !== 'GET') {
      return route.fallback();
    }
    requests += 1;
    return route.fulfill(Array.isArray(answer) ? { json: { items: answer } } : answer);
  });
  return { count: () => requests };
}

/**
 * Uma pessoa conectada com as organizações dadas: as duas respostas de que parte toda página
 * interna.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} [options]
 * @param {object} [options.session] a resposta da sessão; por padrão, {@link SESSION}
 * @param {object[]} [options.organizations] as organizações listadas; por padrão, as três acima
 * @returns {Promise<void>}
 */
export async function signedInWith(
  page,
  { session = SESSION, organizations = [AURORA, LUME, VERTICE] } = {},
) {
  await answerSession(page, signedIn(session));
  await answerOrganizations(page, organizations);
}

/**
 * Responde o logout e registra cada requisição que chegou a ele.
 *
 * @param {import('@playwright/test').Page} page
 * @param {object} answer o que `route.fulfill` recebe
 * @returns {Promise<import('@playwright/test').Request[]>} as requisições, na ordem em que chegam
 */
export async function answerSignOut(page, answer) {
  const requests = [];
  await page.route('**/app/logout', (route) => {
    requests.push(route.request());
    return route.fulfill(answer);
  });
  return requests;
}
